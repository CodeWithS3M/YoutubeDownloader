package com.example.youtubedownloader.domain

enum class DownloaderPlatform(val label: String) {
    YOUTUBE("YouTube"),
    PINTEREST("Pinterest"),
    INSTAGRAM("Instagram")
}

enum class FormatCategory {
    VIDEO,
    MP3,
    IMAGE
}

data class MediaFormatOption(
    val id: String,
    val category: FormatCategory,
    val formatSelector: String,
    val displayQuality: String,
    val containerExt: String,
    val resolutionLabel: String? = null,
    val height: Int? = null,
    val fps: Int? = null,
    val codecSummary: String,
    val estimatedBytes: Long? = null,
    val audioBitrateKbps: Int? = null,
    val isMuxedSource: Boolean = false,
    val badgeText: String? = null,
    val directDownloadUrl: String? = null
)

data class VideoMetadata(
    val originalUrl: String,
    val title: String,
    val uploader: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    val videoFormats: List<MediaFormatOption>,
    val mp3Formats: List<MediaFormatOption>,
    val imageFormats: List<MediaFormatOption> = emptyList(),
    val platform: DownloaderPlatform = DownloaderPlatform.YOUTUBE
) {
    fun availableCategories(): List<FormatCategory> = buildList {
        if (videoFormats.isNotEmpty()) add(FormatCategory.VIDEO)
        if (imageFormats.isNotEmpty()) add(FormatCategory.IMAGE)
        if (mp3Formats.isNotEmpty()) add(FormatCategory.MP3)
    }

    fun formatsFor(category: FormatCategory): List<MediaFormatOption> = when (category) {
        FormatCategory.VIDEO -> videoFormats
        FormatCategory.IMAGE -> imageFormats
        FormatCategory.MP3 -> mp3Formats
    }
}

data class DownloadFolderConfig(
    val customTreeUri: String? = null,
    val displayName: String = DEFAULT_FOLDER_LABEL
) {
    val isDefaultDownloads: Boolean
        get() = customTreeUri == null

    companion object {
        const val DEFAULT_FOLDER_LABEL = "Downloads (Default)"
    }
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    CONVERTING,
    SAVING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadTask(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val formatOption: MediaFormatOption,
    val sourceUrl: String,
    val targetFolderName: String,
    val progress: Float = 0f,
    val etaSeconds: Long? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val statusMessage: String = "Queued",
    val savedUri: String? = null,
    val savedFileName: String? = null,
    val mimeType: String = "video/mp4",
    val errorMessage: String? = null
) {
    val isActive: Boolean
        get() = status == DownloadStatus.QUEUED ||
            status == DownloadStatus.DOWNLOADING ||
            status == DownloadStatus.CONVERTING ||
            status == DownloadStatus.SAVING
}

object FormatFormatting {
    fun formatDuration(seconds: Long): String {
        if (seconds <= 0) return "0:00"
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, secs)
        } else {
            "%d:%02d".format(minutes, secs)
        }
    }

    fun formatFileSize(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return "Size varies"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format("%.2f GB", bytes / gb)
            bytes >= mb -> String.format("%.1f MB", bytes / mb)
            bytes >= kb -> String.format("%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }
}
