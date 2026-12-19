package com.example.youtubedownloader

import com.example.youtubedownloader.data.PinterestEngine
import com.example.youtubedownloader.domain.DownloaderPlatform
import com.example.youtubedownloader.domain.FormatCategory
import com.example.youtubedownloader.domain.UrlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinterestParserTest {

    @Test
    fun detectPlatform_distinguishesYouTubeAndPinterest() {
        assertEquals(
            DownloaderPlatform.PINTEREST,
            UrlParser.detectPlatform("https://www.pinterest.com/pin/123456789/")
        )
        assertEquals(
            DownloaderPlatform.PINTEREST,
            UrlParser.detectPlatform("https://pin.it/3AbCdEf")
        )
        assertEquals(
            DownloaderPlatform.PINTEREST,
            UrlParser.detectPlatform("https://in.pinterest.com/pin/987654321/")
        )
        assertEquals(
            DownloaderPlatform.YOUTUBE,
            UrlParser.detectPlatform("https://youtu.be/dQw4w9WgXcQ")
        )
        assertTrue(UrlParser.isPinterestUrl("https://pin.it/abc123"))
        assertFalse(UrlParser.isPinterestUrl("https://www.youtube.com/watch?v=123"))
    }

    @Test
    fun parsePinHtml_extractsImagePinOriginalUrlAndTitle() {
        val html = """
            <html>
              <head>
                <title>Minimalist Desk Setup | Pinterest</title>
                <meta property="og:title" content="Minimalist Desk Setup | Pinterest" />
                <meta property="og:image" content="https://i.pinimg.com/736x/aa/bb/cc/sample.jpg" />
              </head>
              <body>
                <script>{"url":"https:\/\/i.pinimg.com\/originals\/aa\/bb\/cc\/sample.jpg"}</script>
              </body>
            </html>
        """.trimIndent()

        val metadata = PinterestEngine.parsePinHtml("https://www.pinterest.com/pin/123/", html)
        assertEquals(DownloaderPlatform.PINTEREST, metadata.platform)
        assertEquals("Minimalist Desk Setup", metadata.title)
        assertTrue(metadata.videoFormats.isEmpty())
        assertTrue(metadata.imageFormats.isNotEmpty())
        assertEquals(FormatCategory.IMAGE, metadata.imageFormats.first().category)
        assertEquals(
            "https://i.pinimg.com/originals/aa/bb/cc/sample.jpg",
            metadata.imageFormats.first().directDownloadUrl
        )
    }

    @Test
    fun parsePinHtml_extractsVideoPinMp4AndMp3Option() {
        val html = """
            <html>
              <head>
                <meta property="og:title" content="DIY Woodworking Tip" />
                <meta property="og:image" content="https://i.pinimg.com/736x/11/22/33/thumb.jpg" />
                <meta property="og:video" content="https://v.pinimg.com/videos/mc/720p/11/22/33/clip.mp4" />
              </head>
              <body></body>
            </html>
        """.trimIndent()

        val metadata = PinterestEngine.parsePinHtml("https://www.pinterest.com/pin/456/", html)
        assertEquals(DownloaderPlatform.PINTEREST, metadata.platform)
        assertEquals("DIY Woodworking Tip", metadata.title)
        assertEquals(1, metadata.videoFormats.size)
        assertEquals("720p", metadata.videoFormats.first().displayQuality)
        assertEquals(
            "https://v.pinimg.com/videos/mc/720p/11/22/33/clip.mp4",
            metadata.videoFormats.first().directDownloadUrl
        )
        assertEquals(1, metadata.mp3Formats.size)
    }

    @Test
    fun parsePinHtml_extractsJsonLdVideoAndSortsBestResolutionFirst() {
        val html = """
            <html>
              <head>
                <meta property="og:title" content="Recipe Short" />
                <meta property="og:image" content="https://i.pinimg.com/236x/aa/bb/avatar.jpg" />
                <meta content="https://v1.pinimg.com/videos/mc/480p/aa/bb/low.mp4" property="og:video:secure_url" />
                <script type="application/ld+json">
                  {"@type":"VideoObject","contentUrl":"https:\/\/v1.pinimg.com\/videos\/mc\/1080p\/aa\/bb\/high.mp4"}
                </script>
              </head>
              <body>
                <script>{"url":"https://i.pinimg.com/originals/aa/bb/poster.jpg"}</script>
              </body>
            </html>
        """.trimIndent()

        val metadata = PinterestEngine.parsePinHtml("https://www.pinterest.com/pin/789/", html)
        assertEquals(2, metadata.videoFormats.size)
        assertEquals("1080p", metadata.videoFormats.first().displayQuality)
        assertEquals("480p", metadata.videoFormats[1].displayQuality)
        assertEquals(1, metadata.imageFormats.size)
        assertEquals(
            "https://i.pinimg.com/originals/aa/bb/poster.jpg",
            metadata.imageFormats.first().directDownloadUrl
        )
    }

    @Test
    fun looksLikeVideoPin_detectsUnicodeEscapedHlsStream() {
        val html = """
            <script>
              {"hls":"https:\u002f\u002fv1.pinimg.com\u002fvideos\u002fmc\u002fhls\u002faa\u002fbb\u002fclip.m3u8"}
            </script>
        """.trimIndent()

        assertTrue(PinterestEngine.looksLikeVideoPin(html))
        val metadata = PinterestEngine.parsePinHtml("https://www.pinterest.com/pin/999/", html)
        assertTrue(metadata.videoFormats.isEmpty())
    }

    @Test
    fun parsePinHtml_doesNotLetUnrelatedOriginalsBeatOgImage() {
        val html = """
            <html>
              <head>
                <meta property="og:title" content="Cat Photo | Pinterest" />
                <meta property="og:image" content="https://i.pinimg.com/736x/11/22/33/realpinimage1234.jpg" />
              </head>
              <body>
                <script>
                  {"icon":"https://i.pinimg.com/originals/ff/ee/dd/appgradienticon99.png"}
                  {"orig":"https://i.pinimg.com/originals/11/22/33/realpinimage1234.jpg"}
                </script>
              </body>
            </html>
        """.trimIndent()

        val metadata = PinterestEngine.parsePinHtml("https://www.pinterest.com/pin/555/", html)
        assertEquals(
            "https://i.pinimg.com/originals/11/22/33/realpinimage1234.jpg",
            metadata.imageFormats.first().directDownloadUrl
        )
        assertTrue(metadata.imageFormats.none { it.directDownloadUrl?.contains("appgradienticon99") == true })
    }

    @Test
    fun parsePinHtml_fallsBackToOgImageWhenNoMatchingOriginalExists() {
        val html = """
            <html>
              <head>
                <meta property="og:title" content="Wallpaper | Pinterest" />
                <meta property="og:image" content="https://i.pinimg.com/736x/aa/bb/cc/wallpaperpin1234.jpg" />
              </head>
              <body>
                <script>
                  {"icon":"https://i.pinimg.com/originals/ff/ee/dd/unrelatedbadge99.png"}
                </script>
              </body>
            </html>
        """.trimIndent()

        val metadata = PinterestEngine.parsePinHtml("https://www.pinterest.com/pin/556/", html)
        assertEquals(1, metadata.imageFormats.size)
        assertEquals(
            "https://i.pinimg.com/736x/aa/bb/cc/wallpaperpin1234.jpg",
            metadata.imageFormats.first().directDownloadUrl
        )
    }
}
