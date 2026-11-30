package com.example.camera

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import com.example.grading.ColorGradeExtractor
import com.example.grading.FineTuneAdjustments
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executor

class CineGradeCameraEffect(
    processor: GlColorGradeProcessor,
    onError: (Throwable) -> Unit
) : CameraEffect(
    PREVIEW or VIDEO_CAPTURE,
    processor.glExecutor,
    processor,
    { throwable -> onError(throwable) }
)

class GlColorGradeProcessor : SurfaceProcessor {

    private val glThread = HandlerThread("CineGradeGL").apply { start() }
    private val glHandler = Handler(glThread.looper)
    val glExecutor: Executor = Executor { runnable ->
        if (glThread.isAlive) {
            glHandler.post(runnable)
        }
    }

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var pbufferSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var programId = 0
    private var cameraTexId = 0
    private var lutTexId = 0

    private var aPositionLoc = -1
    private var aTexCoordLoc = -1
    private var uTexMatrixLoc = -1
    private var uCameraTexLoc = -1
    private var uLutTexLoc = -1
    private var uIntensityLoc = -1
    private var uContrastLoc = -1
    private var uSaturationLoc = -1
    private var uWarmthLoc = -1
    private var uFadeLoc = -1
    private var uSplitCompareLoc = -1

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(QUAD_VERTICES)
        .apply { position(0) }

    private val texCoordBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_TEX_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .put(QUAD_TEX_COORDS)
        .apply { position(0) }

    private var inputSurfaceTexture: SurfaceTexture? = null
    private var inputSurface: Surface? = null

    private data class OutputTarget(
        val surfaceOutput: SurfaceOutput,
        val eglSurface: EGLSurface,
        val isPreviewOnly: Boolean
    )

    private val outputTargets = linkedMapOf<SurfaceOutput, OutputTarget>()

    private val rawTexMatrix = FloatArray(16)
    private val outputTexMatrix = FloatArray(16)

    @Volatile
    private var currentLutBytes: ByteArray = ColorGradeExtractor.createIdentityLut()
    private var lutDirty = true

    @Volatile
    private var currentAdjustments: FineTuneAdjustments = FineTuneAdjustments()

    @Volatile
    private var splitCompareEnabled: Boolean = false

    @Volatile
    private var isReleased = false

    init {
        glHandler.post { initGl() }
    }

    fun updateLut(lutBytes: ByteArray) {
        if (lutBytes.size != ColorGradeExtractor.LUT_BYTE_COUNT) return
        currentLutBytes = lutBytes.copyOf()
        glHandler.post {
            lutDirty = true
            uploadPendingLutIfNeeded()
        }
    }

    fun updateAdjustments(adjustments: FineTuneAdjustments) {
        currentAdjustments = adjustments
    }

    fun setSplitCompare(enabled: Boolean) {
        splitCompareEnabled = enabled
    }

    override fun onInputSurface(request: SurfaceRequest) {
        if (isReleased) {
            request.willNotProvideSurface()
            return
        }
        glHandler.post {
            if (isReleased) {
                request.willNotProvideSurface()
                return@post
            }
            ensureGlInitialized()
            releaseInputSurface()

            val resolution = request.resolution
            val st = SurfaceTexture(cameraTexId).apply {
                setDefaultBufferSize(resolution.width, resolution.height)
                setOnFrameAvailableListener({ renderCurrentFrame() }, glHandler)
            }
            val surface = Surface(st)
            inputSurfaceTexture = st
            inputSurface = surface

            request.provideSurface(surface, glExecutor) {
                releaseInputSurface()
            }
        }
    }

    override fun onOutputSurface(surfaceOutput: SurfaceOutput) {
        if (isReleased) {
            surfaceOutput.close()
            return
        }
        glHandler.post {
            if (isReleased) {
                surfaceOutput.close()
                return@post
            }
            ensureGlInitialized()
            val surface = surfaceOutput.getSurface(glExecutor) { event ->
                if (event.eventCode == SurfaceOutput.Event.EVENT_REQUEST_CLOSE) {
                    removeOutputTarget(surfaceOutput)
                }
            }
            val config = eglConfig ?: run {
                surfaceOutput.close()
                return@post
            }
            val eglSurface = try {
                EGL14.eglCreateWindowSurface(
                    eglDisplay,
                    config,
                    surface,
                    intArrayOf(EGL14.EGL_NONE),
                    0
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to create EGLSurface", e)
                EGL14.EGL_NO_SURFACE
            }
            if (eglSurface == EGL14.EGL_NO_SURFACE) {
                surfaceOutput.close()
                return@post
            }
            val isPreviewOnly = (surfaceOutput.targets and CameraEffect.VIDEO_CAPTURE) == 0
            outputTargets[surfaceOutput] = OutputTarget(surfaceOutput, eglSurface, isPreviewOnly)
        }
    }

    fun release() {
        isReleased = true
        glHandler.post {
            outputTargets.values.forEach { target ->
                if (target.eglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(eglDisplay, target.eglSurface)
                }
                target.surfaceOutput.close()
            }
            outputTargets.clear()
            releaseInputSurface()
            releaseGl()
            glThread.quitSafely()
        }
    }

    private fun removeOutputTarget(surfaceOutput: SurfaceOutput) {
        val target = outputTargets.remove(surfaceOutput)
        if (target != null) {
            if (eglDisplay != EGL14.EGL_NO_DISPLAY && pbufferSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, pbufferSurface, pbufferSurface, eglContext)
            }
            if (target.eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, target.eglSurface)
            }
            target.surfaceOutput.close()
        }
    }

    private fun releaseInputSurface() {
        inputSurfaceTexture?.setOnFrameAvailableListener(null)
        inputSurface?.release()
        inputSurface = null
        inputSurfaceTexture?.release()
        inputSurfaceTexture = null
    }

    private fun ensureGlInitialized() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
            initGl()
        }
    }

    private fun initGl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) return

        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        val config = configs[0] ?: error("No suitable EGLConfig found")
        eglConfig = config

        val contextAttribs = intArrayOf(
            EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL14.EGL_NONE
        )
        eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, contextAttribs, 0)

        val pbufferAttribs = intArrayOf(
            EGL14.EGL_WIDTH, 1,
            EGL14.EGL_HEIGHT, 1,
            EGL14.EGL_NONE
        )
        pbufferSurface = EGL14.eglCreatePbufferSurface(eglDisplay, config, pbufferAttribs, 0)
        EGL14.eglMakeCurrent(eglDisplay, pbufferSurface, pbufferSurface, eglContext)

        programId = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPositionLoc = GLES20.glGetAttribLocation(programId, "aPosition")
        aTexCoordLoc = GLES20.glGetAttribLocation(programId, "aTexCoord")
        uTexMatrixLoc = GLES20.glGetUniformLocation(programId, "uTexMatrix")
        uCameraTexLoc = GLES20.glGetUniformLocation(programId, "uCameraTex")
        uLutTexLoc = GLES20.glGetUniformLocation(programId, "uLutTex")
        uIntensityLoc = GLES20.glGetUniformLocation(programId, "uIntensity")
        uContrastLoc = GLES20.glGetUniformLocation(programId, "uContrast")
        uSaturationLoc = GLES20.glGetUniformLocation(programId, "uSaturation")
        uWarmthLoc = GLES20.glGetUniformLocation(programId, "uWarmth")
        uFadeLoc = GLES20.glGetUniformLocation(programId, "uFade")
        uSplitCompareLoc = GLES20.glGetUniformLocation(programId, "uSplitCompare")

        val textures = IntArray(2)
        GLES20.glGenTextures(2, textures, 0)
        cameraTexId = textures[0]
        lutTexId = textures[1]

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val buf = ByteBuffer.allocateDirect(ColorGradeExtractor.LUT_BYTE_COUNT).apply {
            put(currentLutBytes)
            position(0)
        }
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            ColorGradeExtractor.LUT_WIDTH,
            ColorGradeExtractor.LUT_HEIGHT,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            buf
        )
        lutDirty = false
    }

    private fun uploadPendingLutIfNeeded() {
        if (!lutDirty || lutTexId == 0 || eglDisplay == EGL14.EGL_NO_DISPLAY) return
        if (EGL14.eglGetCurrentContext() == EGL14.EGL_NO_CONTEXT && pbufferSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglMakeCurrent(eglDisplay, pbufferSurface, pbufferSurface, eglContext)
        }
        val buf = ByteBuffer.allocateDirect(ColorGradeExtractor.LUT_BYTE_COUNT).apply {
            put(currentLutBytes)
            position(0)
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexId)
        GLES20.glTexSubImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            0,
            0,
            ColorGradeExtractor.LUT_WIDTH,
            ColorGradeExtractor.LUT_HEIGHT,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            buf
        )
        lutDirty = false
    }

    private fun renderCurrentFrame() {
        val st = inputSurfaceTexture ?: return
        if (isReleased) return

        try {
            if (pbufferSurface != EGL14.EGL_NO_SURFACE &&
                EGL14.eglGetCurrentContext() == EGL14.EGL_NO_CONTEXT
            ) {
                EGL14.eglMakeCurrent(eglDisplay, pbufferSurface, pbufferSurface, eglContext)
            }
            st.updateTexImage()
        } catch (e: Exception) {
            Log.w(TAG, "updateTexImage skipped", e)
            return
        }

        if (outputTargets.isEmpty()) return

        st.getTransformMatrix(rawTexMatrix)
        val timestampNs = st.timestamp
        uploadPendingLutIfNeeded()

        val adj = currentAdjustments
        val split = splitCompareEnabled

        for (target in outputTargets.values.toList()) {
            if (!EGL14.eglMakeCurrent(eglDisplay, target.eglSurface, target.eglSurface, eglContext)) {
                continue
            }
            val size = target.surfaceOutput.size
            GLES20.glViewport(0, 0, size.width, size.height)
            target.surfaceOutput.updateTransformMatrix(outputTexMatrix, rawTexMatrix)

            GLES20.glUseProgram(programId)

            vertexBuffer.position(0)
            GLES20.glEnableVertexAttribArray(aPositionLoc)
            GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)

            texCoordBuffer.position(0)
            GLES20.glEnableVertexAttribArray(aTexCoordLoc)
            GLES20.glVertexAttribPointer(aTexCoordLoc, 2, GLES20.GL_FLOAT, false, 0, texCoordBuffer)

            GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, outputTexMatrix, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexId)
            GLES20.glUniform1i(uCameraTexLoc, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTexId)
            GLES20.glUniform1i(uLutTexLoc, 1)

            GLES20.glUniform1f(uIntensityLoc, adj.intensity.coerceIn(0f, 1f))
            GLES20.glUniform1f(uContrastLoc, adj.contrast)
            GLES20.glUniform1f(uSaturationLoc, adj.saturation)
            GLES20.glUniform1f(uWarmthLoc, adj.warmth)
            GLES20.glUniform1f(uFadeLoc, adj.fade)
            // Split-compare overlay is preview-only so recorded video is always 100% graded
            GLES20.glUniform1f(uSplitCompareLoc, if (split && target.isPreviewOnly) 1f else 0f)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            EGLExt.eglPresentationTimeANDROID(eglDisplay, target.eglSurface, timestampNs)
            EGL14.eglSwapBuffers(eglDisplay, target.eglSurface)
        }
    }

    private fun releaseGl() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(
                eglDisplay,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT
            )
            if (programId != 0) GLES20.glDeleteProgram(programId)
            if (cameraTexId != 0 || lutTexId != 0) {
                GLES20.glDeleteTextures(2, intArrayOf(cameraTexId, lutTexId), 0)
            }
            if (pbufferSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, pbufferSurface)
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
            }
            EGL14.eglTerminate(eglDisplay)
        }
        programId = 0
        cameraTexId = 0
        lutTexId = 0
        pbufferSurface = EGL14.EGL_NO_SURFACE
        eglContext = EGL14.EGL_NO_CONTEXT
        eglDisplay = EGL14.EGL_NO_DISPLAY
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            error("GL program link failed: $log")
        }
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            error("Shader compile failed: $log")
        }
        return shader
    }

    companion object {
        private const val TAG = "GlColorGradeProcessor"
        private const val EGL_RECORDABLE_ANDROID = 0x3142

        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f
        )

        private val QUAD_TEX_COORDS = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
        )

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            varying vec2 vScreenUv;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
                vScreenUv = aTexCoord;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            varying vec2 vScreenUv;
            uniform samplerExternalOES uCameraTex;
            uniform sampler2D uLutTex;
            uniform float uIntensity;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uWarmth;
            uniform float uFade;
            uniform float uSplitCompare;

            vec3 sampleLut3D(vec3 c) {
                float bSlice = c.b * 15.0;
                float slice0 = floor(bSlice);
                float slice1 = min(slice0 + 1.0, 15.0);
                float bFrac = bSlice - slice0;
                float u0 = (slice0 * 16.0 + 0.5 + c.r * 15.0) / 256.0;
                float u1 = (slice1 * 16.0 + 0.5 + c.r * 15.0) / 256.0;
                float v  = (0.5 + c.g * 15.0) / 16.0;
                vec3 lut0 = texture2D(uLutTex, vec2(u0, v)).rgb;
                vec3 lut1 = texture2D(uLutTex, vec2(u1, v)).rgb;
                return mix(lut0, lut1, bFrac);
            }

            void main() {
                vec4 raw = texture2D(uCameraTex, vTexCoord);
                vec3 orig = clamp(raw.rgb, 0.0, 1.0);

                if (uSplitCompare > 0.5) {
                    if (abs(vScreenUv.x - 0.5) < 0.0025) {
                        gl_FragColor = vec4(0.96, 0.65, 0.14, 1.0);
                        return;
                    }
                    if (vScreenUv.x < 0.5) {
                        gl_FragColor = vec4(orig, 1.0);
                        return;
                    }
                }

                vec3 lutGraded = sampleLut3D(orig);
                vec3 col = mix(orig, lutGraded, uIntensity);

                // Apply live user fine-tuning controls
                float cScale = 1.0 + uContrast;
                col = clamp((col - 0.5) * cScale + 0.5, 0.0, 1.0);

                float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                col = clamp(mix(vec3(luma), col, 1.0 + uSaturation), 0.0, 1.0);

                // Warmth shift (Red/Blue opponent balance)
                col.r = clamp(col.r + uWarmth * 0.18, 0.0, 1.0);
                col.g = clamp(col.g + uWarmth * 0.03, 0.0, 1.0);
                col.b = clamp(col.b - uWarmth * 0.18, 0.0, 1.0);

                // Film black fade
                col = clamp(uFade + col * (1.0 - uFade * 0.6), 0.0, 1.0);

                gl_FragColor = vec4(col, 1.0);
            }
        """
    }
}
