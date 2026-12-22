package io.github.samolego.canta.ui.component

import kotlin.test.Test
import kotlin.test.assertEquals

class MarkdownImageAspectRatioTest {
    @Test
    fun readmeBadgesKeepTheirWideShape() {
        assertEquals(10f, markdownImageAspectRatio(200, 20, documentImage = true))
    }

    @Test
    fun readmeLongScreenshotsKeepTheirFullHeight() {
        assertEquals(0.1f, markdownImageAspectRatio(100, 1000, documentImage = true))
    }

    @Test
    fun postsKeepTheirExistingCroppedGalleryShape() {
        assertEquals(2.5f, markdownImageAspectRatio(200, 20, documentImage = false))
        assertEquals(0.5f, markdownImageAspectRatio(100, 1000, documentImage = false))
    }

    @Test
    fun invalidDimensionsKeepThePlaceholderRatio() {
        assertEquals(16f / 9f, markdownImageAspectRatio(0, 0, documentImage = true))
    }
}
