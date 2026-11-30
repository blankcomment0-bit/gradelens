package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_looks")
data class SavedLookEntity(
    @PrimaryKey val id: String,
    val name: String,
    val thumbnailFilePath: String,
    val moodLabel: String,
    val paletteCsv: String,
    val shadowTintCsv: String,
    val midtoneTintCsv: String,
    val highlightTintCsv: String,
    val detectedContrast: Float,
    val detectedSaturation: Float,
    val detectedWarmth: Float,
    val detectedFade: Float,
    val lutBytes: ByteArray,
    val createdAt: Long = System.currentTimeMillis()
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SavedLookEntity) return false
        return id == other.id &&
            name == other.name &&
            thumbnailFilePath == other.thumbnailFilePath &&
            createdAt == other.createdAt &&
            lutBytes.contentEquals(other.lutBytes)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + name.hashCode()
        result = 31 * result + lutBytes.contentHashCode()
        return result
    }
}
