package com.example.youtubedownloader

import com.example.youtubedownloader.data.InstagramEngine
import com.example.youtubedownloader.domain.DownloaderPlatform
import com.example.youtubedownloader.domain.FormatCategory
import com.example.youtubedownloader.domain.UrlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramParserTest {

    @Test
    fun detectPlatform_recognizesInstagramLinks() {
        assertEquals(
            DownloaderPlatform.INSTAGRAM,
            UrlParser.detectPlatform("https://www.instagram.com/reel/CxYz12345/?igsh=abc")
        )
        assertEquals(
            DownloaderPlatform.INSTAGRAM,
            UrlParser.detectPlatform("https://instagram.com/p/AbCdEf678/")
        )
        assertEquals(
            DownloaderPlatform.INSTAGRAM,
            UrlParser.detectPlatform("https://instagr.am/p/ShortLink1/")
        )
        assertTrue(UrlParser.isInstagramUrl("https://m.instagram.com/tv/Igtv123/"))
        assertFalse(UrlParser.isInstagramUrl("https://www.pinterest.com/pin/123/"))
        assertFalse(UrlParser.isInstagramUrl("https://www.youtube.com/watch?v=123"))
    }

    @Test
    fun parsePostHtml_extractsReelMp4AndMp3Option() {
        val html = """
            <html>
              <head>
                <meta property="og:title" content="Travel Reel on Instagram: Sunset vibes" />
                <meta property="og:image" content="https://scontent.cdninstagram.com/v/t51/poster.jpg" />
                <meta property="og:video:secure_url" content="https://scontent.cdninstagram.com/v/t50/reel.mp4" />
              </head>
              <body></body>
            </html>
        """.trimIndent()

        val metadata = InstagramEngine.parsePostHtml("https://www.instagram.com/reel/abc/", html)
        assertEquals(DownloaderPlatform.INSTAGRAM, metadata.platform)
        assertEquals("Travel Reel", metadata.title)
        assertEquals(1, metadata.videoFormats.size)
        assertEquals(FormatCategory.VIDEO, metadata.videoFormats.first().category)
        assertEquals(
            "https://scontent.cdninstagram.com/v/t50/reel.mp4",
            metadata.videoFormats.first().directDownloadUrl
        )
        assertEquals(1, metadata.mp3Formats.size)
    }

    @Test
    fun parsePostHtml_extractsPhotoAndFiltersStaticAssets() {
        val html = """
            <html>
              <head>
                <meta property="og:title" content="Mountain View | Instagram" />
                <meta property="og:image" content="https://static.cdninstagram.com/rsrc.php/v3/icon.png" />
                <script type="application/ld+json">
                  {"@type":"ImageObject","image":"https:\/\/scontent.cdninstagram.com\/v\/t51\/photo.jpg"}
                </script>
              </head>
              <body></body>
            </html>
        """.trimIndent()

        val metadata = InstagramEngine.parsePostHtml("https://www.instagram.com/p/xyz/", html)
        assertEquals(DownloaderPlatform.INSTAGRAM, metadata.platform)
        assertEquals("Mountain View", metadata.title)
        assertTrue(metadata.videoFormats.isEmpty())
        assertEquals(1, metadata.imageFormats.size)
        assertEquals(
            "https://scontent.cdninstagram.com/v/t51/photo.jpg",
            metadata.imageFormats.first().directDownloadUrl
        )
    }
}
