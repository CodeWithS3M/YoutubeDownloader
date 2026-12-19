package com.example.youtubedownloader

import com.example.youtubedownloader.domain.UrlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlParserTest {

    @Test
    fun extractFirstUrl_fromSharedYouTubeText_returnsCleanUrl() {
        val shared = "Watch this awesome video! https://youtu.be/dQw4w9WgXcQ?si=12345!"
        assertEquals(
            "https://youtu.be/dQw4w9WgXcQ?si=12345",
            UrlParser.extractFirstUrl(shared)
        )
    }

    @Test
    fun extractFirstUrl_whenNoUrlPresent_returnsNull() {
        assertNull(UrlParser.extractFirstUrl("Just some plain text without a link"))
        assertNull(UrlParser.extractFirstUrl("   "))
        assertNull(UrlParser.extractFirstUrl(null))
    }

    @Test
    fun isYouTubeUrl_recognizesStandardAndShortUrls() {
        assertTrue(UrlParser.isYouTubeUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(UrlParser.isYouTubeUrl("https://m.youtube.com/shorts/abc123"))
        assertTrue(UrlParser.isYouTubeUrl("https://music.youtube.com/watch?v=xyz"))
        assertTrue(UrlParser.isYouTubeUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertFalse(UrlParser.isYouTubeUrl("https://example.com/video"))
        assertFalse(UrlParser.isYouTubeUrl("not a url"))
    }

    @Test
    fun sanitizeFileName_removesIllegalCharactersAndPreservesReadableTitle() {
        val sanitized = UrlParser.sanitizeFileName("""My Video: Best / Part * 1? <2026>""")
        assertFalse(sanitized.contains(':'))
        assertFalse(sanitized.contains('/'))
        assertFalse(sanitized.contains('*'))
        assertFalse(sanitized.contains('?'))
        assertFalse(sanitized.contains('<'))
        assertFalse(sanitized.contains('>'))
        assertEquals("My Video_ Best _ Part _ 1_ _2026_", sanitized)
    }

    @Test
    fun sanitizeFileName_whenEmptyOrDots_returnsFallback() {
        assertEquals("video_download", UrlParser.sanitizeFileName("..."))
        assertEquals("video_download", UrlParser.sanitizeFileName("   "))
    }
}
