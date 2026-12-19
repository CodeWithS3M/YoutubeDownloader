package com.example.youtubedownloader.domain

/**
 * Parses, validates, and extracts YouTube and media URLs from raw user input or shared text.
 */
object UrlParser {

    private val URL_REGEX = Regex(
        """https?://[^\s<>"{}|\\^`\[\]]+""",
        RegexOption.IGNORE_CASE
    )

    private val YOUTUBE_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtu.be",
        "www.youtu.be",
        "youtube-nocookie.com",
        "www.youtube-nocookie.com"
    )

    private val INSTAGRAM_HOSTS = setOf(
        "instagram.com",
        "www.instagram.com",
        "m.instagram.com",
        "instagr.am",
        "www.instagr.am",
        "ddinstagram.com",
        "www.ddinstagram.com"
    )

    /**
     * Extracts the first HTTP/HTTPS URL from arbitrary text (such as a Share sheet payload).
     * Trailing punctuation commonly appended in shared text is trimmed.
     */
    fun extractFirstUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val match = URL_REGEX.find(rawText.trim()) ?: return null
        return match.value.trimEnd('.', ',', ';', ')', ']', '!', '?')
    }

    /**
     * Returns true if [url] is an HTTP/HTTPS URL pointing to YouTube.
     */
    fun isYouTubeUrl(url: String?): Boolean {
        val candidate = extractFirstUrl(url) ?: return false
        val host = extractHost(candidate)?.lowercase() ?: return false
        return host in YOUTUBE_HOSTS || host.endsWith(".youtube.com")
    }

    /**
     * Returns true if [url] is an HTTP/HTTPS URL pointing to Pinterest (including pin.it short links).
     */
    fun isPinterestUrl(url: String?): Boolean {
        val candidate = extractFirstUrl(url) ?: return false
        val host = extractHost(candidate)?.lowercase() ?: return false
        return host == "pin.it" ||
            host == "www.pin.it" ||
            host == "pinterest.com" ||
            host.endsWith(".pinterest.com") ||
            host.startsWith("pinterest.") ||
            host.contains(".pinterest.")
    }

    /**
     * Returns true if [url] is an HTTP/HTTPS URL pointing to Instagram (reels, posts, tv, stories).
     */
    fun isInstagramUrl(url: String?): Boolean {
        val candidate = extractFirstUrl(url) ?: return false
        val host = extractHost(candidate)?.lowercase() ?: return false
        return host in INSTAGRAM_HOSTS || host.endsWith(".instagram.com")
    }

    /**
     * Detects the platform for a given URL, or null if it doesn't match a supported platform.
     */
    fun detectPlatform(url: String?): DownloaderPlatform? = when {
        isPinterestUrl(url) -> DownloaderPlatform.PINTEREST
        isInstagramUrl(url) -> DownloaderPlatform.INSTAGRAM
        isYouTubeUrl(url) -> DownloaderPlatform.YOUTUBE
        else -> null
    }

    /**
     * Returns true if [input] is a valid HTTP/HTTPS URL suitable for fetching via yt-dlp.
     */
    fun isSupportedHttpUrl(input: String?): Boolean {
        val candidate = extractFirstUrl(input) ?: return false
        val host = extractHost(candidate) ?: return false
        return host.contains('.') && candidate.length >= 10
    }

    /**
     * Extracts host portion without relying on android.net.Uri so unit tests run purely on JVM.
     */
    internal fun extractHost(url: String): String? {
        val withoutScheme = url
            .removePrefix("https://")
            .removePrefix("http://")
            .takeIf { it.length != url.length }
            ?: return null
        val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostOnly = authority.substringAfterLast('@').substringBefore(':')
        return hostOnly.takeIf { it.isNotBlank() }
    }

    /**
     * Sanitizes a video title for safe cross-filesystem file naming.
     */
    fun sanitizeFileName(rawTitle: String, maxLength: Int = 80): String {
        val cleaned = rawTitle
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('.')
        if (cleaned.isEmpty()) return "video_download"
        return if (cleaned.length > maxLength) {
            cleaned.take(maxLength).trimEnd()
        } else {
            cleaned
        }
    }
}
