package com.example.grading

import androidx.compose.runtime.Immutable

enum class LookSourceType {
    ORIGINAL,
    BUILTIN,
    CUSTOM_PHOTO
}

@Immutable
data class FineTuneAdjustments(
    val intensity: Float = 0.88f,     // 0f..1f
    val contrast: Float = 0f,         // -0.4f..0.4f
    val saturation: Float = 0f,       // -0.6f..0.6f
    val warmth: Float = 0f,           // -0.4f..0.4f
    val fade: Float = 0f              // 0f..0.25f
)

@Immutable
data class ColorGradeProfile(
    val id: String,
    val name: String,
    val sourceType: LookSourceType,
    val thumbnailResId: Int? = null,
    val thumbnailFilePath: String? = null,
    val moodLabel: String,
    val paletteColors: List<Int>,       // 5 ARGB colors extracted from reference photo
    val shadowTintRgb: Triple<Float, Float, Float>,
    val midtoneTintRgb: Triple<Float, Float, Float>,
    val highlightTintRgb: Triple<Float, Float, Float>,
    val detectedContrast: Float,
    val detectedSaturation: Float,
    val detectedWarmth: Float,
    val detectedFade: Float,
    val lutBytes: ByteArray,            // 256 * 16 * 4 RGBA bytes for 16x16x16 3D LUT
    val isSavedPreset: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ColorGradeProfile) return false
        return id == other.id &&
            name == other.name &&
            sourceType == other.sourceType &&
            thumbnailResId == other.thumbnailResId &&
            thumbnailFilePath == other.thumbnailFilePath &&
            moodLabel == other.moodLabel &&
            paletteColors == other.paletteColors &&
            isSavedPreset == other.isSavedPreset &&
            lutBytes.contentEquals(other.lutBytes)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + sourceType.hashCode()
        result = 31 * result + lutBytes.contentHashCode()
        return result
    }
}
