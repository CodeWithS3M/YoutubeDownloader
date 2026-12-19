package com.example.youtubedownloader

import com.example.youtubedownloader.data.YoutubeDlEngine
import com.example.youtubedownloader.domain.FormatCategory
import com.example.youtubedownloader.domain.FormatFormatting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatMappingTest {

    @Test
    fun buildVideoOptions_sortsByHeightDescendingAndMergesAdaptiveAudio() {
        val formats = listOf(
            YoutubeDlEngine.RawFormat(
                formatId = "18",
                ext = "mp4",
                width = 640,
                height = 360,
                fps = 30,
                tbr = 500.0,
                vcodec = "avc1.42001E",
                acodec = "mp4a.40.2",
                fileSize = 10_000_000L,
                fileSizeApproximate = 0L
            ),
            YoutubeDlEngine.RawFormat(
                formatId = "137",
                ext = "mp4",
                width = 1920,
                height = 1080,
                fps = 60,
                tbr = 4000.0,
                vcodec = "avc1.64002a",
                acodec = "none",
                fileSize = 40_000_000L,
                fileSizeApproximate = 0L
            ),
            YoutubeDlEngine.RawFormat(
                formatId = "140",
                ext = "m4a",
                width = 0,
                height = 0,
                fps = 0,
                tbr = 128.0,
                vcodec = "none",
                acodec = "mp4a.40.2",
                fileSize = 5_000_000L,
                fileSizeApproximate = 0L
            )
        )

        val videoOptions = YoutubeDlEngine.buildVideoOptions(formats, durationSeconds = 180L)
        assertEquals(2, videoOptions.size)
        assertEquals("1080p", videoOptions[0].displayQuality)
        assertEquals(FormatCategory.VIDEO, videoOptions[0].category)
        assertEquals("137+bestaudio[ext=m4a]/137+bestaudio/best", videoOptions[0].formatSelector)
        assertEquals(45_000_000L, videoOptions[0].estimatedBytes)
        assertEquals(60, videoOptions[0].fps)

        assertEquals("360p", videoOptions[1].displayQuality)
        assertEquals("18", videoOptions[1].formatSelector)
        assertTrue(videoOptions[1].isMuxedSource)
    }

    @Test
    fun buildMp3Options_returnsDistinctBitratePresetsWithEstimatedSizes() {
        val mp3Options = YoutubeDlEngine.buildMp3Options(emptyList(), durationSeconds = 200L)
        assertEquals(4, mp3Options.size)
        assertTrue(mp3Options.all { it.category == FormatCategory.MP3 })
        assertTrue(mp3Options.all { it.containerExt == "MP3" })
        assertEquals(320, mp3Options[0].audioBitrateKbps)
        assertEquals(8_000_000L, mp3Options[0].estimatedBytes)
        assertEquals(192, mp3Options[1].audioBitrateKbps)
    }

    @Test
    fun formatFormatting_formatsDurationAndSizeCorrectly() {
        assertEquals("3:25", FormatFormatting.formatDuration(205L))
        assertEquals("1:01:05", FormatFormatting.formatDuration(3665L))
        assertEquals("10.0 MB", FormatFormatting.formatFileSize(10L * 1024L * 1024L))
        assertEquals("Size varies", FormatFormatting.formatFileSize(null))
    }
}
