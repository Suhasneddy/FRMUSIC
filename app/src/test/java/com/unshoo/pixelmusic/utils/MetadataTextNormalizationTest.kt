package com.unshoo.pixelmusic.utils

import java.nio.charset.Charset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MetadataTextNormalizationTest {

    @Test
    fun `repairs Arabic metadata decoded with the wrong charset`() {
        val expected = "بحث"
        val garbled = String(
            expected.toByteArray(Charsets.UTF_8),
            Charset.forName("windows-1252")
        )

        assertEquals(expected, garbled.normalizeMetadataText())
    }

    @Test
    fun `repairs existing Latin mojibake`() {
        assertEquals("Albümü", "AlbÃ¼mÃ¼".normalizeMetadataText())
    }

    @Test
    fun `preserves legitimate names containing slashed O`() {
        assertEquals("Ørjan", "Ørjan".normalizeMetadataText())
    }
}
