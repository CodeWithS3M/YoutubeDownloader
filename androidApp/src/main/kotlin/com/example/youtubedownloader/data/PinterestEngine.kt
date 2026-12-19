package com.example.youtubedownloader.data

import android.content.Context
import com.example.youtubedownloader.domain.DownloaderPlatform
import com.example.youtubedownloader.domain.FormatCategory
import com.example.youtubedownloader.domain.MediaFormatOption
import com.example.youtubedownloader.domain.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Extracts metadata and downloadable video/image streams from Pinterest pin URLs (including pin.it).
 */
object PinterestEngine {

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private const val ESC_SLASH = """(?:\\/|\\u002[fF]|/)"""
    private const val URL_BODY = """(?:\\/|\\u002[fF]|[^\s"'<>\\])+"""

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    private val META_OG_TITLE = Regex(
        """<meta[^>]+(?:property|name)=["']og:title["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val META_OG_TITLE_ALT = Regex(
        """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']og:title["']""",
        RegexOption.IGNORE_CASE
    )
    private val HTML_TITLE = Regex(
        """<title[^>]*>(.*?)</title>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val META_OG_IMAGE = Regex(
        """<meta[^>]+(?:property|name)=["']og:image["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val META_OG_IMAGE_ALT = Regex(
        """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']og:image["']""",
        RegexOption.IGNORE_CASE
    )
    private val META_TWITTER_IMAGE = Regex(
        """<meta[^>]+(?:property|name)=["']twitter:image(?::src)?["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val META_OG_VIDEO = Regex(
        """<meta[^>]+(?:property|name)=["']og:video(?::secure_url|:url)?["'][^>]+content=["']([^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val META_OG_VIDEO_ALT = Regex(
        """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']og:video(?::secure_url|:url)?["']""",
        RegexOption.IGNORE_CASE
    )
    private val JSON_LD_SCRIPT = Regex(
        """<script[^>]+type=["']application/ld\+json["'][^>]*>(.*?)</script>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val JSON_LD_CONTENT_URL = Regex(
        """"contentUrl"\s*:\s*"([^"]+)"""",
        RegexOption.IGNORE_CASE
    )
    private val JSON_LD_IMAGE = Regex(
        """"image"\s*:\s*"([^"]+)"""",
        RegexOption.IGNORE_CASE
    )
    private val JSON_LD_THUMBNAIL = Regex(
        """"thumbnailUrl"\s*:\s*"([^"]+)"""",
        RegexOption.IGNORE_CASE
    )
    private val PINIMG_VIDEO_MP4 = Regex(
        """https?:$ESC_SLASH${ESC_SLASH}v[0-9]*\.pinimg\.com${ESC_SLASH}videos${ESC_SLASH}$URL_BODY\.mp4""",
        RegexOption.IGNORE_CASE
    )
    private val PINIMG_VIDEO_M3U8 = Regex(
        """https?:$ESC_SLASH${ESC_SLASH}v[0-9]*\.pinimg\.com${ESC_SLASH}videos${ESC_SLASH}$URL_BODY\.m3u8""",
        RegexOption.IGNORE_CASE
    )
    private val PINIMG_IMAGE_ORIGINALS = Regex(
        """https?:$ESC_SLASH${ESC_SLASH}i\.pinimg\.com${ESC_SLASH}originals${ESC_SLASH}$URL_BODY\.(?:jpg|jpeg|png|webp|gif)""",
        RegexOption.IGNORE_CASE
    )
    private val PINIMG_IMAGE_LARGE = Regex(
        """https?:$ESC_SLASH${ESC_SLASH}i\.pinimg\.com$ESC_SLASH(?:736x|564x)${ESC_SLASH}$URL_BODY\.(?:jpg|jpeg|png|webp|gif)""",
        RegexOption.IGNORE_CASE
    )

    suspend fun fetchPinMetadata(context: Context, rawUrl: String): VideoMetadata =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(rawUrl)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            val (finalUrl, html) = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Pinterest returned HTTP ${response.code}")
                }
                val resolvedUrl = response.request.url.toString()
                val body = response.body?.string().orEmpty()
                resolvedUrl to body
            }

            val parsed = parsePinHtml(finalUrl, html)
            val needsYtDlpVideoCheck = parsed.videoFormats.isEmpty() && looksLikeVideoPin(html)

            if (needsYtDlpVideoCheck || (parsed.videoFormats.isEmpty() && parsed.imageFormats.isEmpty())) {
                val ytMetadata = runCatching {
                    YoutubeDlEngine.fetchMetadata(context, finalUrl)
                }.getOrNull()

                if (ytMetadata != null && ytMetadata.videoFormats.isNotEmpty()) {
                    return@withContext ytMetadata.copy(
                        originalUrl = finalUrl,
                        title = ytMetadata.title.takeIf {
                            it.isNotBlank() && !it.equals("YouTube Video", ignoreCase = true)
                        } ?: parsed.title,
                        uploader = "Pinterest",
                        thumbnailUrl = ytMetadata.thumbnailUrl ?: parsed.thumbnailUrl,
                        imageFormats = parsed.imageFormats,
                        platform = DownloaderPlatform.PINTEREST
                    )
                }
            }

            if (parsed.videoFormats.isNotEmpty() || parsed.imageFormats.isNotEmpty()) {
                return@withContext parsed
            }

            throw IOException("Could not find downloadable media on this Pinterest pin.")
        }

    suspend fun downloadDirectMedia(
        mediaUrl: String,
        tempOutputDir: File,
        preferredExt: String,
        onProgress: (progress: Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        if (!tempOutputDir.exists()) {
            tempOutputDir.mkdirs()
        }
        val cleanExt = preferredExt.lowercase().ifBlank { "jpg" }
        val outputFile = File(tempOutputDir, "pinterest_pin.$cleanExt")

        val acceptHeader = when (cleanExt) {
            "mp4", "webm", "mov" -> "video/*,*/*;q=0.8"
            else -> "image/avif,image/webp,image/png,image/jpeg,image/*,*/*;q=0.8"
        }

        val request = Request.Builder()
            .url(mediaUrl)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", acceptHeader)
            .header("Referer", "https://www.pinterest.com/")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to download pin media (HTTP ${response.code})")
            }

            val contentType = response.header("Content-Type")?.lowercase().orEmpty()
            if (contentType.startsWith("text/html") ||
                contentType.startsWith("application/json") ||
                contentType.startsWith("text/plain") ||
                contentType.contains("mpegurl")
            ) {
                throw IOException("Pinterest returned unsupported content type ($contentType).")
            }

            val body = response.body ?: throw IOException("Empty response body from Pinterest.")
            val totalBytes = body.contentLength()
            var downloadedBytes = 0L
            var lastReportedPct = -1

            try {
                body.byteStream().use { input ->
                    outputFile.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                val pct = ((downloadedBytes.toDouble() / totalBytes.toDouble()) * 100.0)
                                    .toFloat()
                                    .coerceIn(0f, 100f)
                                val intPct = pct.toInt()
                                if (intPct != lastReportedPct) {
                                    lastReportedPct = intPct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                runCatching { outputFile.delete() }
                throw t
            }

            if (downloadedBytes <= 0L) {
                runCatching { outputFile.delete() }
                throw IOException("Downloaded Pinterest file is empty.")
            }
            if (totalBytes > 0L && downloadedBytes < totalBytes) {
                runCatching { outputFile.delete() }
                throw IOException(
                    "Incomplete Pinterest download ($downloadedBytes of $totalBytes bytes)."
                )
            }
        }
        onProgress(100f)
        outputFile
    }

    internal fun looksLikeVideoPin(html: String): Boolean {
        if (PINIMG_VIDEO_M3U8.containsMatchIn(html)) return true
        val lower = html.lowercase()
        return lower.contains("\"@type\":\"videoobject\"") ||
            lower.contains("\"@type\": \"videoobject\"") ||
            lower.contains("\"video_list\"") ||
            lower.contains("\"story_pin_data\"") ||
            lower.contains("v.pinimg.com/videos") ||
            lower.contains("v1.pinimg.com/videos")
    }

    internal fun parsePinHtml(pinUrl: String, html: String): VideoMetadata {
        val rawTitle = META_OG_TITLE.find(html)?.groupValues?.getOrNull(1)
            ?: META_OG_TITLE_ALT.find(html)?.groupValues?.getOrNull(1)
            ?: HTML_TITLE.find(html)?.groupValues?.getOrNull(1)
            ?: "Pinterest Pin"

        val cleanTitle = decodeHtmlEntities(rawTitle)
            .replace(Regex("""\s*\|\s*Pinterest\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+on Pinterest\s*$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { "Pinterest Pin" }

        val ogImage = META_OG_IMAGE.find(html)?.groupValues?.getOrNull(1)
            ?: META_OG_IMAGE_ALT.find(html)?.groupValues?.getOrNull(1)
            ?: META_TWITTER_IMAGE.find(html)?.groupValues?.getOrNull(1)

        val jsonLdBlocks = JSON_LD_SCRIPT.findAll(html).map { it.groupValues[1] }.toList()
        val structuredVideoCandidates = buildList {
            META_OG_VIDEO.findAll(html).forEach { add(cleanEscapedUrl(it.groupValues[1])) }
            META_OG_VIDEO_ALT.findAll(html).forEach { add(cleanEscapedUrl(it.groupValues[1])) }
            jsonLdBlocks.forEach { block ->
                JSON_LD_CONTENT_URL.findAll(block).forEach {
                    add(cleanEscapedUrl(it.groupValues[1]))
                }
            }
        }
            .filter { isDirectMp4Url(it) }
            .distinct()

        val videoCandidates = (structuredVideoCandidates.ifEmpty {
            PINIMG_VIDEO_MP4.findAll(html)
                .map { cleanEscapedUrl(it.value) }
                .filter { isDirectMp4Url(it) }
                .distinct()
                .toList()
        })
            .sortedByDescending { videoQualityScore(it) }

        val videoFormats = videoCandidates.mapIndexed { index, url ->
            val qualityHint = when {
                url.contains("1080") -> "1080p"
                url.contains("720") -> "720p"
                url.contains("480") -> "480p"
                url.contains("360") -> "360p"
                url.contains("240") -> "240p"
                index == 0 -> "HD Video"
                else -> "MP4 (${index + 1})"
            }
            MediaFormatOption(
                id = "pin_video_$index",
                category = FormatCategory.VIDEO,
                formatSelector = "best",
                displayQuality = qualityHint,
                containerExt = "MP4",
                codecSummary = "Pinterest Video (MP4)",
                badgeText = if (index == 0) "Best" else null,
                directDownloadUrl = url
            )
        }

        val cleanedOgImage = ogImage?.let(::cleanEscapedUrl)?.takeIf(::isValidPinImageUrl)
        val jsonLdImages = buildList {
            jsonLdBlocks.forEach { block ->
                JSON_LD_IMAGE.findAll(block).forEach { add(cleanEscapedUrl(it.groupValues[1])) }
                JSON_LD_THUMBNAIL.findAll(block).forEach { add(cleanEscapedUrl(it.groupValues[1])) }
            }
        }
            .filter(::isValidPinImageUrl)
            .distinct()

        // Match /originals/ and large URLs against the actual pin's image key so site chrome,
        // app icons, and unrelated "More like this" images never outrank the pin itself.
        val anchorKeys = buildList {
            cleanedOgImage?.let { extractPinImageKey(it)?.let(::add) }
            jsonLdImages.forEach { extractPinImageKey(it)?.let(::add) }
        }.toSet()

        val allOriginalUrls = PINIMG_IMAGE_ORIGINALS.findAll(html)
            .map { cleanEscapedUrl(it.value) }
            .filter(::isValidPinImageUrl)
            .distinct()
            .toList()

        val allLargeUrls = PINIMG_IMAGE_LARGE.findAll(html)
            .map { cleanEscapedUrl(it.value) }
            .filter(::isValidPinImageUrl)
            .distinct()
            .toList()

        val matchedOriginals = if (anchorKeys.isNotEmpty()) {
            allOriginalUrls.filter { url -> extractPinImageKey(url) in anchorKeys }
        } else {
            emptyList()
        }

        val matchedLarge = if (anchorKeys.isNotEmpty()) {
            allLargeUrls.filter { url -> extractPinImageKey(url) in anchorKeys }
        } else {
            emptyList()
        }

        val primaryCandidates = buildList {
            addAll(matchedOriginals)
            jsonLdImages.forEach { add(it) }
            cleanedOgImage?.let { add(it) }
            addAll(matchedLarge)
        }
            .distinct()
            .sortedByDescending { imageQualityScore(it) }

        val imageCandidates = primaryCandidates.ifEmpty {
            // Only scan the whole HTML when neither og:image nor JSON-LD identified the pin image.
            (allOriginalUrls + allLargeUrls)
                .distinct()
                .sortedByDescending { imageQualityScore(it) }
        }

        val imageFormats = imageCandidates
            .take(3)
            .mapIndexed { index, url ->
                val ext = url.substringBefore('?').substringAfterLast('.', "jpg")
                    .lowercase()
                    .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") }
                    ?: "jpg"
                val isOriginal = url.contains("/originals/", ignoreCase = true)
                val label = when {
                    isOriginal -> "Original Quality"
                    url.contains("/736x/", ignoreCase = true) -> "Large (736px)"
                    url.contains("/564x/", ignoreCase = true) -> "Medium (564px)"
                    index == 0 -> "High Quality"
                    else -> "Image (${index + 1})"
                }
                MediaFormatOption(
                    id = "pin_image_$index",
                    category = FormatCategory.IMAGE,
                    formatSelector = "image",
                    displayQuality = label,
                    containerExt = ext.uppercase(),
                    codecSummary = "Pinterest Pin Image",
                    badgeText = if (isOriginal) "Original" else null,
                    directDownloadUrl = url
                )
            }

        val mp3Formats = if (videoFormats.isNotEmpty()) {
            listOf(
                MediaFormatOption(
                    id = "pin_mp3_192k",
                    category = FormatCategory.MP3,
                    formatSelector = "bestaudio/best",
                    displayQuality = "192 kbps",
                    containerExt = "MP3",
                    codecSummary = "Pin Audio (FFmpeg MP3)",
                    audioBitrateKbps = 192,
                    badgeText = "Audio"
                )
            )
        } else {
            emptyList()
        }

        val thumbnail = imageCandidates.firstOrNull() ?: ogImage?.let(::cleanEscapedUrl)

        return VideoMetadata(
            originalUrl = pinUrl,
            title = cleanTitle,
            uploader = "Pinterest",
            durationSeconds = 0L,
            thumbnailUrl = thumbnail,
            videoFormats = videoFormats,
            mp3Formats = mp3Formats,
            imageFormats = imageFormats,
            platform = DownloaderPlatform.PINTEREST
        )
    }

    private fun isDirectMp4Url(url: String): Boolean {
        return url.startsWith("http", ignoreCase = true) &&
            url.substringBefore('?').endsWith(".mp4", ignoreCase = true)
    }

    private fun isValidPinImageUrl(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val lower = url.lowercase()
        return !lower.contains("75x75") &&
            !lower.contains("140x140") &&
            !lower.contains("/236x/") &&
            !lower.contains("/avatars/") &&
            !lower.contains("/user/") &&
            !lower.contains("s.pinimg.com") &&
            !lower.contains("/webapp/") &&
            !lower.contains("favicon") &&
            !lower.contains("apple-touch") &&
            !lower.contains("sprite") &&
            !lower.contains("default_profile")
    }

    private fun extractPinImageKey(url: String): String? {
        val fileName = url.substringBefore('?').substringAfterLast('/')
        if (fileName.isBlank()) return null
        val stem = fileName.substringBeforeLast('.')
        return stem.lowercase().takeIf { it.length >= 4 }
    }

    private fun videoQualityScore(url: String): Int = when {
        url.contains("1080") -> 1080
        url.contains("720") -> 720
        url.contains("480") -> 480
        url.contains("360") -> 360
        url.contains("240") -> 240
        else -> 500
    }

    private fun imageQualityScore(url: String): Int = when {
        url.contains("/originals/", ignoreCase = true) -> 3
        url.contains("/736x/", ignoreCase = true) -> 2
        url.contains("/564x/", ignoreCase = true) -> 1
        else -> 0
    }

    private fun cleanEscapedUrl(raw: String): String {
        return raw
            .replace("\\/", "/")
            .replace("\\u002F", "/")
            .replace("\\u002f", "/")
            .replace("&amp;", "&")
            .trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
    }
}
