package com.example.data

import com.example.grading.ColorGradeProfile
import com.example.grading.LookSourceType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class CineGradeRepository(private val dao: CineGradeDao) {

    val savedLooks: Flow<List<ColorGradeProfile>> = dao.getSavedLooks().map { entities ->
        entities.map { it.toProfile() }
    }

    val recordedClips: Flow<List<RecordedClipEntity>> = dao.getRecordedClips()

    suspend fun saveLook(profile: ColorGradeProfile, customName: String) {
        val thumbPath = profile.thumbnailFilePath ?: ""
        dao.insertLook(
            SavedLookEntity(
                id = profile.id,
                name = customName.trim().ifEmpty { profile.name },
                thumbnailFilePath = thumbPath,
                moodLabel = profile.moodLabel,
                paletteCsv = profile.paletteColors.joinToString(",") { it.toString() },
                shadowTintCsv = profile.shadowTintRgb.toCsv(),
                midtoneTintCsv = profile.midtoneTintRgb.toCsv(),
                highlightTintCsv = profile.highlightTintRgb.toCsv(),
                detectedContrast = profile.detectedContrast,
                detectedSaturation = profile.detectedSaturation,
                detectedWarmth = profile.detectedWarmth,
                detectedFade = profile.detectedFade,
                lutBytes = profile.lutBytes
            )
        )
    }

    suspend fun deleteLook(id: String) {
        dao.deleteLookById(id)
    }

    suspend fun addRecordedClip(
        uriString: String,
        displayName: String,
        lookName: String,
        durationMs: Long
    ) {
        dao.insertClip(
            RecordedClipEntity(
                uriString = uriString,
                displayName = displayName,
                lookName = lookName,
                durationMs = durationMs
            )
        )
    }

    suspend fun deleteClip(id: Long) {
        dao.deleteClipById(id)
    }

    private fun SavedLookEntity.toProfile(): ColorGradeProfile {
        val palette = paletteCsv.split(",")
            .mapNotNull { it.toIntOrNull() }
            .ifEmpty { listOf(0xFF222222.toInt(), 0xFF555555.toInt(), 0xFF888888.toInt(), 0xFFBBBBBB.toInt(), 0xFFEEEEEE.toInt()) }
        return ColorGradeProfile(
            id = id,
            name = name,
            sourceType = LookSourceType.CUSTOM_PHOTO,
            thumbnailResId = null,
            thumbnailFilePath = thumbnailFilePath.ifBlank { null },
            moodLabel = moodLabel,
            paletteColors = palette,
            shadowTintRgb = shadowTintCsv.toFloatTriple(),
            midtoneTintRgb = midtoneTintCsv.toFloatTriple(),
            highlightTintRgb = highlightTintCsv.toFloatTriple(),
            detectedContrast = detectedContrast,
            detectedSaturation = detectedSaturation,
            detectedWarmth = detectedWarmth,
            detectedFade = detectedFade,
            lutBytes = lutBytes,
            isSavedPreset = true
        )
    }

    private fun Triple<Float, Float, Float>.toCsv(): String = "$first,$second,$third"

    private fun String.toFloatTriple(): Triple<Float, Float, Float> {
        val parts = split(",").mapNotNull { it.toFloatOrNull() }
        return if (parts.size == 3) Triple(parts[0], parts[1], parts[2]) else Triple(0f, 0f, 0f)
    }
}
