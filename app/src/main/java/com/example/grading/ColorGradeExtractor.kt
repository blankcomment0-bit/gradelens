package com.example.grading

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object ColorGradeExtractor {

    const val LUT_SIZE = 16
    const val LUT_WIDTH = LUT_SIZE * LUT_SIZE // 256
    const val LUT_HEIGHT = LUT_SIZE           // 16
    const val LUT_BYTE_COUNT = LUT_WIDTH * LUT_HEIGHT * 4 // 16,384 bytes

    fun createIdentityLut(): ByteArray {
        val bytes = ByteArray(LUT_BYTE_COUNT)
        for (b in 0 until LUT_SIZE) {
            for (g in 0 until LUT_SIZE) {
                for (r in 0 until LUT_SIZE) {
                    val x = b * LUT_SIZE + r
                    val idx = (g * LUT_WIDTH + x) * 4
                    bytes[idx] = ((r * 255f) / (LUT_SIZE - 1)).toInt().coerceIn(0, 255).toByte()
                    bytes[idx + 1] = ((g * 255f) / (LUT_SIZE - 1)).toInt().coerceIn(0, 255).toByte()
                    bytes[idx + 2] = ((b * 255f) / (LUT_SIZE - 1)).toInt().coerceIn(0, 255).toByte()
                    bytes[idx + 3] = 255.toByte()
                }
            }
        }
        return bytes
    }

    fun createOriginalProfile(): ColorGradeProfile {
        return ColorGradeProfile(
            id = "builtin_original",
            name = "Original",
            sourceType = LookSourceType.ORIGINAL,
            moodLabel = "Natural Sensor",
            paletteColors = listOf(
                0xFF2B2F3A.toInt(),
                0xFF565E70.toInt(),
                0xFF8B94A8.toInt(),
                0xFFC4CBD8.toInt(),
                0xFFF0F3F8.toInt()
            ),
            shadowTintRgb = Triple(0f, 0f, 0f),
            midtoneTintRgb = Triple(0f, 0f, 0f),
            highlightTintRgb = Triple(0f, 0f, 0f),
            detectedContrast = 0f,
            detectedSaturation = 0f,
            detectedWarmth = 0f,
            detectedFade = 0f,
            lutBytes = createIdentityLut(),
            isSavedPreset = true
        )
    }

    fun extractFromResource(
        context: Context,
        id: String,
        name: String,
        resId: Int
    ): ColorGradeProfile {
        val options = BitmapFactory.Options().apply {
            inSampleSize = 4
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeResource(context.resources, resId, options)
            ?: return createOriginalProfile().copy(id = id, name = name)
        val profile = extractFromBitmap(
            bitmap = bitmap,
            id = id,
            name = name,
            sourceType = LookSourceType.BUILTIN,
            thumbnailResId = resId,
            thumbnailFilePath = null,
            isSavedPreset = true
        )
        bitmap.recycle()
        return profile
    }

    fun extractFromUri(
        context: Context,
        uri: Uri,
        customName: String? = null
    ): ColorGradeProfile? {
        val decoded = decodeSampledBitmapFromUri(context, uri, maxDim = 256) ?: return null
        val id = "photo_${UUID.randomUUID().toString().take(8)}"
        val thumbDir = File(context.filesDir, "look_thumbs").apply { mkdirs() }
        val thumbFile = File(thumbDir, "$id.jpg")
        FileOutputStream(thumbFile).use { out ->
            decoded.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        val lookName = customName ?: "Photo Grade"
        val profile = extractFromBitmap(
            bitmap = decoded,
            id = id,
            name = lookName,
            sourceType = LookSourceType.CUSTOM_PHOTO,
            thumbnailResId = null,
            thumbnailFilePath = thumbFile.absolutePath,
            isSavedPreset = false
        )
        decoded.recycle()
        return profile
    }

    fun extractFromBitmap(
        bitmap: Bitmap,
        id: String,
        name: String,
        sourceType: LookSourceType,
        thumbnailResId: Int? = null,
        thumbnailFilePath: String? = null,
        isSavedPreset: Boolean = false
    ): ColorGradeProfile {
        val scaled = if (bitmap.width > 96 || bitmap.height > 96) {
            Bitmap.createScaledBitmap(bitmap, 96, 96, true)
        } else {
            bitmap
        }
        val width = scaled.width
        val height = scaled.height
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return extractFromPixels(
            pixels = pixels,
            id = id,
            name = name,
            sourceType = sourceType,
            thumbnailResId = thumbnailResId,
            thumbnailFilePath = thumbnailFilePath,
            isSavedPreset = isSavedPreset
        )
    }

    fun extractFromPixels(
        pixels: IntArray,
        id: String,
        name: String,
        sourceType: LookSourceType,
        thumbnailResId: Int? = null,
        thumbnailFilePath: String? = null,
        isSavedPreset: Boolean = false
    ): ColorGradeProfile {
        val total = pixels.size.coerceAtLeast(1)
        val lumaHist = IntArray(256)

        var shadowWeightSum = 0f
        var shadowR = 0f
        var shadowG = 0f
        var shadowB = 0f

        var midWeightSum = 0f
        var midR = 0f
        var midG = 0f
        var midB = 0f

        var highWeightSum = 0f
        var highR = 0f
        var highG = 0f
        var highB = 0f

        var satSum = 0f
        var warmthSum = 0f

        // 12 hue bins (30 deg each) for dominant harmonic color attraction
        val hueBinWeight = FloatArray(12)
        val hueBinR = FloatArray(12)
        val hueBinG = FloatArray(12)
        val hueBinB = FloatArray(12)

        // Palette buckets across 5 tonal bands
        val bandBestScore = FloatArray(5) { -1f }
        val bandBestColor = IntArray(5) { 0xFF444444.toInt() }

        for (px in pixels) {
            val r = ((px shr 16) and 0xFF) / 255f
            val g = ((px shr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f

            val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
            val lumaBin = (luma * 255f).toInt().coerceIn(0, 255)
            lumaHist[lumaBin]++

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC
            val sat = if (maxC > 0.001f) delta / maxC else 0f
            satSum += sat
            warmthSum += (r - b)

            // Chroma offset relative to pixel luminance
            val cR = r - luma
            val cG = g - luma
            val cB = b - luma

            // Smooth membership weights for Shadow / Midtone / Highlight wheels
            val wShadow = (1f - smoothstep(0.12f, 0.42f, luma))
            val wHigh = smoothstep(0.58f, 0.88f, luma)
            val wMid = (1f - wShadow - wHigh).coerceAtLeast(0f)

            shadowWeightSum += wShadow
            shadowR += cR * wShadow
            shadowG += cG * wShadow
            shadowB += cB * wShadow

            midWeightSum += wMid
            midR += cR * wMid
            midG += cG * wMid
            midB += cB * wMid

            highWeightSum += wHigh
            highR += cR * wHigh
            highG += cG * wHigh
            highB += cB * wHigh

            if (sat > 0.14f && luma in 0.08f..0.92f) {
                val hueDeg = computeHueDegrees(r, g, b, maxC, delta)
                val bin = ((hueDeg / 30f).toInt()).coerceIn(0, 11)
                val weight = sat * (0.4f + 0.6f * (1f - abs(luma - 0.5f) * 1.4f).coerceAtLeast(0f))
                hueBinWeight[bin] += weight
                hueBinR[bin] += cR * weight
                hueBinG[bin] += cG * weight
                hueBinB[bin] += cB * weight
            }

            // Pick representative swatch per tonal band
            val band = ((luma * 4.99f).toInt()).coerceIn(0, 4)
            val score = sat * 0.7f + 0.3f * (1f - abs(luma - (band * 0.2f + 0.1f)))
            if (score > bandBestScore[band]) {
                bandBestScore[band] = score
                bandBestColor[band] = px or 0xFF000000.toInt()
            }
        }

        // Compute luminance percentiles
        val p02 = percentileFromHist(lumaHist, total, 0.02f)
        val p15 = percentileFromHist(lumaHist, total, 0.15f)
        val p50 = percentileFromHist(lumaHist, total, 0.50f)
        val p85 = percentileFromHist(lumaHist, total, 0.85f)
        val p98 = percentileFromHist(lumaHist, total, 0.98f)

        val avgSat = satSum / total
        val avgWarmth = warmthSum / total

        // Normalize shadow/midtone/highlight chroma vectors
        val sTint = normalizeTint(shadowR, shadowG, shadowB, shadowWeightSum, scale = 0.85f)
        val mTint = normalizeTint(midR, midG, midB, midWeightSum, scale = 0.78f)
        val hTint = normalizeTint(highR, highG, highB, highWeightSum, scale = 0.80f)

        // Contrast & film fade parameters inferred from photo dynamic range
        val spread = (p85 - p15).coerceIn(0.20f, 0.85f)
        val contrastFactor = when {
            spread > 0.62f -> 1.18f + (spread - 0.62f) * 0.65f
            spread < 0.42f -> 0.86f + (spread - 0.20f) * 0.45f
            else -> 1.0f + (spread - 0.50f) * 0.7f
        }.coerceIn(0.84f, 1.36f)

        // Black-point film fade if shadows in photo are lifted
        val blackLift = if (p02 > 0.04f) ((p02 - 0.04f) * 0.55f).coerceIn(0f, 0.095f) else 0f
        val highlightCompress = if (p98 < 0.94f) (0.94f - p98) * 0.35f else 0f

        // Midtone gamma shift
        val gammaShift = ((0.46f - p50) * 0.35f).coerceIn(-0.14f, 0.14f)

        // Saturation scaling matched to photo chromatic richness
        val satMultiplier = when {
            avgSat < 0.07f -> 0.15f // Near monochrome/silver film
            avgSat < 0.20f -> 0.72f + (avgSat - 0.07f) * 1.5f
            avgSat > 0.42f -> 1.15f + (avgSat - 0.42f) * 0.75f
            else -> 0.92f + (avgSat - 0.20f) * 1.05f
        }.coerceIn(0.12f, 1.38f)

        // Top 2 dominant hue sectors for subtle harmonic color pull
        val topBins = hueBinWeight.indices
            .sortedByDescending { hueBinWeight[it] }
            .take(2)
            .filter { hueBinWeight[it] > total * 0.015f }

        val dominantTargets = topBins.map { bin ->
            val w = hueBinWeight[bin].coerceAtLeast(1e-4f)
            Triple(hueBinR[bin] / w, hueBinG[bin] / w, hueBinB[bin] / w)
        }

        // Synthesize 16x16x16 3D LUT
        val lutBytes = ByteArray(LUT_BYTE_COUNT)
        for (bIdx in 0 until LUT_SIZE) {
            val bIn = bIdx.toFloat() / (LUT_SIZE - 1)
            for (gIdx in 0 until LUT_SIZE) {
                val gIn = gIdx.toFloat() / (LUT_SIZE - 1)
                for (rIdx in 0 until LUT_SIZE) {
                    val rIn = rIdx.toFloat() / (LUT_SIZE - 1)

                    // 1. Apply perceptual tone curve (S-curve contrast + gamma + film fade)
                    var r = applyToneCurve(rIn, contrastFactor, gammaShift, blackLift, highlightCompress)
                    var g = applyToneCurve(gIn, contrastFactor, gammaShift, blackLift, highlightCompress)
                    var b = applyToneCurve(bIn, contrastFactor, gammaShift, blackLift, highlightCompress)

                    val luma = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)

                    // 2. Apply saturation matched to reference photo
                    r = luma + (r - luma) * satMultiplier
                    g = luma + (g - luma) * satMultiplier
                    b = luma + (b - luma) * satMultiplier

                    // 3. Apply 3-way Shadow / Midtone / Highlight split toning from photo
                    val wS = 1f - smoothstep(0.08f, 0.44f, luma)
                    val wH = smoothstep(0.56f, 0.92f, luma)
                    val wM = (1f - wS - wH).coerceAtLeast(0f)

                    // Weight split-toning slightly softer on pure blacks/whites so clipping stays clean
                    val chromaEnvelope = sin(luma.coerceIn(0.02f, 0.98f) * PI).toFloat().pow(0.65f)
                    val tintStrength = (0.55f + 0.45f * chromaEnvelope)

                    r += (sTint.first * wS + mTint.first * wM + hTint.first * wH) * tintStrength
                    g += (sTint.second * wS + mTint.second * wM + hTint.second * wH) * tintStrength
                    b += (sTint.third * wS + mTint.third * wM + hTint.third * wH) * tintStrength

                    // 4. Subtle harmonic hue attraction toward reference photo's dominant chromatic signature
                    if (dominantTargets.isNotEmpty() && satMultiplier > 0.3f) {
                        val pixelMax = max(r, max(g, b))
                        val pixelMin = min(r, min(g, b))
                        val pixelSat = if (pixelMax > 0.01f) (pixelMax - pixelMin) / pixelMax else 0f
                        if (pixelSat > 0.08f) {
                            val pCR = r - luma
                            val pCG = g - luma
                            val pCB = b - luma
                            var bestSim = -1f
                            var bestTarget = dominantTargets.first()
                            for (target in dominantTargets) {
                                val sim = cosineSim(pCR, pCG, pCB, target.first, target.second, target.third)
                                if (sim > bestSim) {
                                    bestSim = sim
                                    bestTarget = target
                                }
                            }
                            if (bestSim > 0.15f) {
                                val pull = 0.22f * bestSim * pixelSat.coerceAtMost(0.75f)
                                r += (bestTarget.first - pCR) * pull * 0.45f
                                g += (bestTarget.second - pCG) * pull * 0.45f
                                b += (bestTarget.third - pCB) * pull * 0.45f
                            }
                        }
                    }

                    val x = bIdx * LUT_SIZE + rIdx
                    val outIdx = (gIdx * LUT_WIDTH + x) * 4
                    lutBytes[outIdx] = (r.coerceIn(0f, 1f) * 255f).toInt().toByte()
                    lutBytes[outIdx + 1] = (g.coerceIn(0f, 1f) * 255f).toInt().toByte()
                    lutBytes[outIdx + 2] = (b.coerceIn(0f, 1f) * 255f).toInt().toByte()
                    lutBytes[outIdx + 3] = 255.toByte()
                }
            }
        }

        val moodLabel = buildMoodLabel(
            sTint = sTint,
            hTint = hTint,
            contrastFactor = contrastFactor,
            satMultiplier = satMultiplier,
            blackLift = blackLift,
            avgWarmth = avgWarmth
        )

        return ColorGradeProfile(
            id = id,
            name = name,
            sourceType = sourceType,
            thumbnailResId = thumbnailResId,
            thumbnailFilePath = thumbnailFilePath,
            moodLabel = moodLabel,
            paletteColors = bandBestColor.toList(),
            shadowTintRgb = sTint,
            midtoneTintRgb = mTint,
            highlightTintRgb = hTint,
            detectedContrast = (contrastFactor - 1f).coerceIn(-0.4f, 0.4f),
            detectedSaturation = (satMultiplier - 1f).coerceIn(-0.6f, 0.6f),
            detectedWarmth = (avgWarmth * 0.8f).coerceIn(-0.4f, 0.4f),
            detectedFade = blackLift,
            lutBytes = lutBytes,
            isSavedPreset = isSavedPreset
        )
    }

    /**
     * CPU helper used for verifying LUT accuracy in unit tests and thumbnail previews.
     */
    fun applyLutToRgb(
        r: Float,
        g: Float,
        b: Float,
        lutBytes: ByteArray,
        intensity: Float = 1f
    ): Triple<Float, Float, Float> {
        val rf = r.coerceIn(0f, 1f) * (LUT_SIZE - 1)
        val gf = g.coerceIn(0f, 1f) * (LUT_SIZE - 1)
        val bf = b.coerceIn(0f, 1f) * (LUT_SIZE - 1)

        val r0 = rf.toInt().coerceIn(0, LUT_SIZE - 2)
        val g0 = gf.toInt().coerceIn(0, LUT_SIZE - 2)
        val b0 = bf.toInt().coerceIn(0, LUT_SIZE - 2)
        val dr = rf - r0
        val dg = gf - g0
        val db = bf - b0

        fun sample(ri: Int, gi: Int, bi: Int): Triple<Float, Float, Float> {
            val x = bi * LUT_SIZE + ri
            val idx = (gi * LUT_WIDTH + x) * 4
            return Triple(
                (lutBytes[idx].toInt() and 0xFF) / 255f,
                (lutBytes[idx + 1].toInt() and 0xFF) / 255f,
                (lutBytes[idx + 2].toInt() and 0xFF) / 255f
            )
        }

        fun lerp3(
            a: Triple<Float, Float, Float>,
            bVal: Triple<Float, Float, Float>,
            t: Float
        ): Triple<Float, Float, Float> {
            return Triple(
                a.first + (bVal.first - a.first) * t,
                a.second + (bVal.second - a.second) * t,
                a.third + (bVal.third - a.third) * t
            )
        }

        val c000 = sample(r0, g0, b0)
        val c100 = sample(r0 + 1, g0, b0)
        val c010 = sample(r0, g0 + 1, b0)
        val c110 = sample(r0 + 1, g0 + 1, b0)
        val c001 = sample(r0, g0, b0 + 1)
        val c101 = sample(r0 + 1, g0, b0 + 1)
        val c011 = sample(r0, g0 + 1, b0 + 1)
        val c111 = sample(r0 + 1, g0 + 1, b0 + 1)

        val c00 = lerp3(c000, c100, dr)
        val c10 = lerp3(c010, c110, dr)
        val c01 = lerp3(c001, c101, dr)
        val c11 = lerp3(c011, c111, dr)

        val c0 = lerp3(c00, c10, dg)
        val c1 = lerp3(c01, c11, dg)
        val graded = lerp3(c0, c1, db)

        val t = intensity.coerceIn(0f, 1f)
        return Triple(
            r + (graded.first - r) * t,
            g + (graded.second - g) * t,
            b + (graded.third - b) * t
        )
    }

    private fun applyToneCurve(
        x: Float,
        contrast: Float,
        gammaShift: Float,
        blackLift: Float,
        highlightCompress: Float
    ): Float {
        // Soft gamma adjustment
        val gamma = (1.0f - gammaShift).coerceIn(0.75f, 1.35f)
        var v = x.coerceIn(0f, 1f).pow(gamma)
        // S-curve contrast around 0.5 pivot
        v = ((v - 0.5f) * contrast + 0.5f).coerceIn(0f, 1f)
        // Film fade (lift blacks, gently compress peak highlights)
        v = blackLift + v * (1f - blackLift - highlightCompress)
        return v.coerceIn(0f, 1f)
    }

    private fun normalizeTint(
        sumR: Float,
        sumG: Float,
        sumB: Float,
        weightSum: Float,
        scale: Float
    ): Triple<Float, Float, Float> {
        if (weightSum < 1e-4f) return Triple(0f, 0f, 0f)
        val r = (sumR / weightSum) * scale
        val g = (sumG / weightSum) * scale
        val b = (sumB / weightSum) * scale
        val mag = sqrt(r * r + g * g + b * b)
        val maxMag = 0.24f
        return if (mag > maxMag) {
            val k = maxMag / mag
            Triple(r * k, g * k, b * k)
        } else {
            Triple(r, g, b)
        }
    }

    private fun percentileFromHist(hist: IntArray, total: Int, p: Float): Float {
        val target = (total * p).toInt()
        var acc = 0
        for (i in hist.indices) {
            acc += hist[i]
            if (acc >= target) return i / 255f
        }
        return 1f
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun computeHueDegrees(r: Float, g: Float, b: Float, maxC: Float, delta: Float): Float {
        if (delta < 1e-5f) return 0f
        var hue = when (maxC) {
            r -> ((g - b) / delta) % 6f
            g -> ((b - r) / delta) + 2f
            else -> ((r - g) / delta) + 4f
        } * 60f
        if (hue < 0f) hue += 360f
        return hue
    }

    private fun cosineSim(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float): Float {
        val m1 = sqrt(x1 * x1 + y1 * y1 + z1 * z1)
        val m2 = sqrt(x2 * x2 + y2 * y2 + z2 * z2)
        if (m1 < 1e-5f || m2 < 1e-5f) return 0f
        return (x1 * x2 + y1 * y2 + z1 * z2) / (m1 * m2)
    }

    private fun buildMoodLabel(
        sTint: Triple<Float, Float, Float>,
        hTint: Triple<Float, Float, Float>,
        contrastFactor: Float,
        satMultiplier: Float,
        blackLift: Float,
        avgWarmth: Float
    ): String {
        if (satMultiplier < 0.28f) return "Monochrome Film"
        val shadowTone = when {
            sTint.third > sTint.first + 0.03f && sTint.second >= sTint.first -> "Teal Shadows"
            sTint.third > sTint.first + 0.03f -> "Cool Shadows"
            sTint.first > sTint.third + 0.03f -> "Warm Shadows"
            sTint.second > sTint.first + 0.025f -> "Emerald Shadows"
            else -> if (blackLift > 0.03f) "Matte Blacks" else "Neutral Blacks"
        }
        val highlightTone = when {
            hTint.first > hTint.third + 0.03f -> "Golden Highlights"
            hTint.third > hTint.first + 0.03f -> "Crisp Blue Highlights"
            avgWarmth > 0.08f -> "Amber Glow"
            contrastFactor > 1.14f -> "High Contrast"
            else -> "Balanced Tones"
        }
        return "$shadowTone · $highlightTone"
    }

    private fun decodeSampledBitmapFromUri(
        context: Context,
        uri: Uri,
        maxDim: Int
    ): Bitmap? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sampleSize = 1
            while (srcW / sampleSize > maxDim * 2 || srcH / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } catch (_: Exception) {
            null
        }
    }
}
