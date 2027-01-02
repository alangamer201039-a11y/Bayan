package com.example

import com.example.model.ReadingFontSize
import com.example.ui.theme.BayanTypography
import com.example.ui.theme.scaled
import org.junit.Assert.assertTrue
import org.junit.Test

class TextScaleTest {
    @Test
    fun `each reading size changes the app text styles`() {
        val (small, medium, large) = ReadingFontSize.entries.map { BayanTypography.scaled(it.scale) }
        assertTrue(small.titleMedium.fontSize.value < medium.titleMedium.fontSize.value)
        assertTrue(medium.titleMedium.fontSize.value < large.titleMedium.fontSize.value)
        assertTrue(small.bodyMedium.fontSize.value < large.bodyMedium.fontSize.value)
    }
}
