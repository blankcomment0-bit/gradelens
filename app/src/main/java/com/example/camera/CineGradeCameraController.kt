package com.example.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

class CineGradeCameraController(
    private val context: Context,
    val processor: GlColorGradeProcessor
) {
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var previewView: PreviewView? = null

    private var currentLensFacing: Int = CameraSelector.LENS_FACING_BACK
    private var torchEnabled: Boolean = false

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lensFacing: Int,
        onError: (String) -> Unit
    ) {
        this.previewView = previewView
        this.currentLensFacing = lensFacing

        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }

                val qualitySelector = QualitySelector.fromOrderedList(
                    listOf(Quality.FHD, Quality.HD, Quality.SD),
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
                )
                val recorder = Recorder.Builder()
                    .setQualitySelector(qualitySelector)
                    .build()
                val capture = VideoCapture.withOutput(recorder)
                videoCapture = capture

                val cameraEffect = CineGradeCameraEffect(processor) { err ->
                    onError(err.localizedMessage ?: "Color grading processor error")
                }

                val selector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()

                val useCaseGroup = UseCaseGroup.Builder()
                    .addUseCase(preview)
                    .addUseCase(capture)
                    .addEffect(cameraEffect)
                    .build()

                provider.unbindAll()
                camera = provider.bindToLifecycle(lifecycleOwner, selector, useCaseGroup)
                if (torchEnabled && lensFacing == CameraSelector.LENS_FACING_BACK) {
                    camera?.cameraControl?.enableTorch(true)
                } else {
                    torchEnabled = false
                }
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Failed to start camera")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun setTorch(enabled: Boolean): Boolean {
        val cam = camera ?: return false
        if (!cam.cameraInfo.hasFlashUnit()) return false
        torchEnabled = enabled
        cam.cameraControl.enableTorch(enabled)
        return true
    }

    fun hasFlash(): Boolean = camera?.cameraInfo?.hasFlashUnit() == true

    fun focusAt(x: Float, y: Float) {
        val pv = previewView ?: return
        val cam = camera ?: return
        val point = pv.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point).build()
        cam.cameraControl.startFocusAndMetering(action)
    }

    fun setZoomLinear(linearZoom: Float) {
        camera?.cameraControl?.setLinearZoom(linearZoom.coerceIn(0f, 1f))
    }

    @SuppressLint("MissingPermission")
    fun startRecording(
        withAudio: Boolean,
        lookName: String,
        onStarted: () -> Unit,
        onDurationTick: (Long) -> Unit,
        onFinalized: (uri: Uri?, displayName: String, durationMs: Long, error: String?) -> Unit
    ): Boolean {
        val capture = videoCapture ?: return false
        if (activeRecording != null) return false

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())
        val safeLook = lookName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(18)
        val displayName = "CineGrade_${safeLook}_$timestamp.mp4"

        var pendingRecording = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CineGrade")
            }
            val outputOptions = MediaStoreOutputOptions.Builder(
                context.contentResolver,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            )
                .setContentValues(contentValues)
                .build()
            capture.output.prepareRecording(context, outputOptions)
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "CineGrade")
                .apply { mkdirs() }
            val file = File(dir, displayName)
            val outputOptions = FileOutputOptions.Builder(file).build()
            capture.output.prepareRecording(context, outputOptions)
        }

        if (withAudio) {
            pendingRecording = pendingRecording.withAudioEnabled()
        }

        activeRecording = pendingRecording.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> onStarted()
                is VideoRecordEvent.Status -> {
                    val durationMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                    onDurationTick(durationMs)
                }
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    val durationMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                    if (event.hasError()) {
                        onFinalized(null, displayName, durationMs, "Recording error (${event.error})")
                    } else {
                        val rawUri = event.outputResults.outputUri
                        val finalUri = if (rawUri.scheme == "file" && rawUri.path != null) {
                            FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                File(rawUri.path!!)
                            )
                        } else {
                            rawUri
                        }
                        onFinalized(finalUri, displayName, durationMs, null)
                    }
                }
            }
        }
        return true
    }

    fun stopRecording() {
        activeRecording?.stop()
    }

    fun release() {
        activeRecording?.stop()
        activeRecording = null
        cameraProvider?.unbindAll()
        processor.release()
    }
}
