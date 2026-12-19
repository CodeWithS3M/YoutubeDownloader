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
 * Extracts metadata and downloadable video/image/audio streams from Instagram Reels, posts, and TV links.
 * Uses yt-dlp first (fast, supports reels/videos/audio) and falls back to structured HTML metadata for photos.
 */
object InstagramEngine {

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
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

    suspend fun fetchPostMetadata(context: Context, rawUrl: String): VideoMetadata =
        withContext(Dispatchers.IO) {
            val ytMetadata = runCatching {
                YoutubeDlEngine.fetchMetadata(context, rawUrl)
            }.getOrNull()

            if (ytMetadata != null && ytMetadata.videoFormats.isNotEmpty()) {
                return@withContext ytMetadata.copy(
                    platform = DownloaderPlatform.INSTAGRAM,
                    uploader = ytMetadata.uploader.takeIf {
                        it.isNotBlank() && !it.equals("Unknown Channel", ignoreCase = true)
                    } ?: "Instagram"
                )
            }

            // Fallback to HTML meta/JSON-LD extraction (handles photo posts & restricted previews)
            val request = Request.Builder()
                .url(rawUrl)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()

            val (finalUrl, html) = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Instagram returned HTTP ${response.code}")
                }
                response.request.url.toString() to response.body.string()
            }

            val parsed = parsePostHtml(finalUrl, html)
            if (parsed.videoFormats.isNotEmpty() || parsed.imageFormats.isNotEmpty()) {
                return@withContext parsed
            }

            throw IOException(
                "Could not find downloadable media on this Instagram link. " +
                    "Make sure the post/reel is public."
            )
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
        val outputFile = File(tempOutputDir, "instagram_media.$cleanExt")

        val acceptHeader = when (cleanExt) {
            "mp4", "webm", "mov" -> "video/*,*/*;q=0.8"
            else -> "image/avif,image/webp,image/png,image/jpeg,image/*,*/*;q=0.8"
        }

        val request = Request.Builder()
            .url(mediaUrl)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", acceptHeader)
            .header("Referer", "https://www.instagram.com/")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to download Instagram media (HTTP ${response.code})")
            }

            val contentType = response.header("Content-Type")?.lowercase().orEmpty()
            if (contentType.startsWith("text/html") ||
                contentType.startsWith("application/json") ||
                contentType.startsWith("text/plain") ||
                contentType.contains("mpegurl")
            ) {
                throw IOException("Instagram returned unsupported content type ($contentType).")
            }

            val body = response.body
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
                throw IOException("Downloaded Instagram file is empty.")
            }
            if (totalBytes > 0L && downloadedBytes < totalBytes) {
                runCatching { outputFile.delete() }
                throw IOException(
                    "Incomplete Instagram download ($downloadedBytes of $totalBytes bytes)."
                )
            }
        }
        onProgress(100f)
        outputFile
    }

    internal fun parsePostHtml(postUrl: String, html: String): VideoMetadata {
        val rawTitle = META_OG_TITLE.find(html)?.groupValues?.getOrNull(1)
            ?: META_OG_TITLE_ALT.find(html)?.groupValues?.getOrNull(1)
            ?: HTML_TITLE.find(html)?.groupValues?.getOrNull(1)
            ?: "Instagram Post"

        val cleanTitle = decodeHtmlEntities(rawTitle)
            .replace(Regex("""\s*\|\s*Instagram\s*$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+on Instagram.*$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { "Instagram Post" }

        val jsonLdBlocks = JSON_LD_SCRIPT.findAll(html).map { it.groupValues[1] }.toList()

        val videoCandidates = buildList {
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

        val videoFormats = videoCandidates.mapIndexed { index, url ->
            MediaFormatOption(
                id = "ig_video_$index",
                category = FormatCategory.VIDEO,
                formatSelector = "best",
                displayQuality = if (index == 0) "HD Video" else "MP4 (${index + 1})",
                containerExt = "MP4",
                codecSummary = "Instagram Video (MP4)",
                badgeText = if (index == 0) "Best" else null,
                directDownloadUrl = url
            )
        }

        val ogImage = META_OG_IMAGE.find(html)?.groupValues?.getOrNull(1)
            ?: META_OG_IMAGE_ALT.find(html)?.groupValues?.getOrNull(1)
            ?: META_TWITTER_IMAGE.find(html)?.groupValues?.getOrNull(1)

        val imageCandidates = buildList {
            ogImage?.let { add(cleanEscapedUrl(it)) }
            jsonLdBlocks.forEach { block ->
                JSON_LD_IMAGE.findAll(block).forEach {
                    add(cleanEscapedUrl(it.groupValues[1]))
                }
            }
        }
            .filter(::isValidInstagramImageUrl)
            .distinct()

        val imageFormats = imageCandidates
            .take(3)
            .mapIndexed { index, url ->
                val ext = url.substringBefore('?').substringAfterLast('.', "jpg")
                    .lowercase()
                    .takeIf { it in setOf("jpg", "jpeg", "png", "webp") }
                    ?: "jpg"
                MediaFormatOption(
                    id = "ig_image_$index",
                    category = FormatCategory.IMAGE,
                    formatSelector = "image",
                    displayQuality = if (index == 0) "Original Quality" else "Image (${index + 1})",
                    containerExt = ext.uppercase(),
                    codecSummary = "Instagram Post Image",
                    badgeText = if (index == 0) "Original" else null,
                    directDownloadUrl = url
                )
            }

        val mp3Formats = if (videoFormats.isNotEmpty()) {
            listOf(
                MediaFormatOption(
                    id = "ig_mp3_192k",
                    category = FormatCategory.MP3,
                    formatSelector = "bestaudio/best",
                    displayQuality = "192 kbps",
                    containerExt = "MP3",
                    codecSummary = "Reel Audio (FFmpeg MP3)",
                    audioBitrateKbps = 192,
                    badgeText = "Audio"
                )
            )
        } else {
            emptyList()
        }

        return VideoMetadata(
            originalUrl = postUrl,
            title = cleanTitle,
            uploader = "Instagram",
            durationSeconds = 0L,
            thumbnailUrl = imageCandidates.firstOrNull(),
            videoFormats = videoFormats,
            mp3Formats = mp3Formats,
            imageFormats = imageFormats,
            platform = DownloaderPlatform.INSTAGRAM
        )
    }

    private fun isDirectMp4Url(url: String): Boolean {
        return url.startsWith("http", ignoreCase = true) &&
            url.substringBefore('?').endsWith(".mp4", ignoreCase = true)
    }

    private fun isValidInstagramImageUrl(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val lower = url.lowercase()
        return !lower.contains("static.cdninstagram.com") &&
            !lower.contains("/rsrc.php/") &&
            !lower.contains("favicon") &&
            !lower.contains("apple-touch") &&
            !lower.contains("sprite") &&
            !lower.contains("s150x150") &&
            !lower.contains("s320x320")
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
