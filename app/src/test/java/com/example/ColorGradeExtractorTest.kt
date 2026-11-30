package com.example

import com.example.grading.ColorGradeExtractor
import com.example.grading.LookSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorGradeExtractorTest {

    @Test
    fun identityLut_preservesMidGray() {
        val lut = ColorGradeExtractor.createIdentityLut()
        assertEquals(ColorGradeExtractor.LUT_BYTE_COUNT, lut.size)

        val (r, g, b) = ColorGradeExtractor.applyLutToRgb(0.5f, 0.5f, 0.5f, lut, 1f)
        assertEquals(0.5f, r, 0.02f)
        assertEquals(0.5f, g, 0.02f)
        assertEquals(0.5f, b, 0.02f)
    }

    @Test
    fun warmGoldenPhoto_shiftsNeutralGrayTowardWarmAmber() {
        val warmRgb = (0xFF shl 24) or (235 shl 16) or (165 shl 8) or 70
        val pixels = IntArray(32 * 32) { warmRgb }

        val profile = ColorGradeExtractor.extractFromPixels(
            pixels = pixels,
            id = "test_warm",
            name = "Warm Test",
            sourceType = LookSourceType.CUSTOM_PHOTO
        )
        assertEquals(ColorGradeExtractor.LUT_BYTE_COUNT, profile.lutBytes.size)
        assertEquals(5, profile.paletteColors.size)

        val (r, _, b) = ColorGradeExtractor.applyLutToRgb(0.5f, 0.5f, 0.5f, profile.lutBytes, 1f)
        assertTrue("Expected warm red > blue, got r=$r, b=$b", r > b + 0.05f)
    }

    @Test
    fun coolTealPhoto_shiftsNeutralGrayTowardCoolTeal() {
        val tealRgb = (0xFF shl 24) or (40 shl 16) or (160 shl 8) or 185
        val pixels = IntArray(32 * 32) { tealRgb }

        val profile = ColorGradeExtractor.extractFromPixels(
            pixels = pixels,
            id = "test_teal",
            name = "Teal Test",
            sourceType = LookSourceType.CUSTOM_PHOTO
        )
        val (r, _, b) = ColorGradeExtractor.applyLutToRgb(0.5f, 0.5f, 0.5f, profile.lutBytes, 1f)
        assertTrue("Expected cool blue > red, got r=$r, b=$b", b > r + 0.05f)
    }
}
