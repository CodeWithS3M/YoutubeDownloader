package com.example.youtubedownloader.data

import android.content.Context
import androidx.core.content.edit
import com.example.youtubedownloader.domain.FormatCategory
import com.example.youtubedownloader.domain.MediaFormatOption
import com.example.youtubedownloader.domain.VideoMetadata
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Wraps initialization, metadata extraction, and yt-dlp + FFmpeg execution.
 */
object YoutubeDlEngine {

    private const val PREFS_NAME = "ytdlp_engine_prefs"
    private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
    private const val UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L // 24 hours
    private const val PROGRESS_EMIT_INTERVAL_MS = 250L

    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updateMutex = Mutex()
    @Volatile
    private var initDeferred: CompletableDeferred<Result<Unit>>? = null
    @Volatile
    private var updateSucceededThisSession = false
    @Volatile
    private var autoUpdateStarted = false

    fun initAsync(context: Context) {
        if (initDeferred != null) return
        val deferred = CompletableDeferred<Result<Unit>>()
        initDeferred = deferred
        val appContext = context.applicationContext
        initScope.launch {
            val result = runCatching {
                YoutubeDL.getInstance().init(appContext)
                FFmpeg.getInstance().init(appContext)
                Unit
            }
            deferred.complete(result)
            if (result.isSuccess && !autoUpdateStarted) {
                autoUpdateStarted = true
                if (shouldCheckForUpdate(appContext)) {
                    runCatching { updateEngine(appContext) }
                }
            }
        }
    }

    private fun shouldCheckForUpdate(context: Context): Boolean {
        if (installedVersion(context).isNullOrBlank()) return true
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCheckMs = prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)
        return (System.currentTimeMillis() - lastCheckMs) >= UPDATE_CHECK_INTERVAL_MS
    }

    private fun recordUpdateCheck(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit {
                putLong(KEY_LAST_UPDATE_CHECK_MS, System.currentTimeMillis())
            }
    }

    suspend fun ensureInitialized(context: Context) {
        if (initDeferred == null) {
            initAsync(context)
        }
        val result = initDeferred!!.await()
        result.getOrThrow()
    }

    fun installedVersion(context: Context): String? {
        return runCatching { YoutubeDL.getInstance().version(context.applicationContext) }.getOrNull()
    }

    suspend fun updateEngine(context: Context): String = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        updateMutex.withLock {
            val appContext = context.applicationContext
            var lastError: Throwable? = null
            repeat(2) { attempt ->
                try {
                    val status = YoutubeDL.getInstance().updateYoutubeDL(
                        appContext,
                        YoutubeDL.UpdateChannel._STABLE
                    )
                    updateSucceededThisSession = true
                    recordUpdateCheck(appContext)
                    return@withLock status?.name ?: "ALREADY_UP_TO_DATE"
                } catch (t: Throwable) {
                    lastError = t
                    if (attempt == 0) {
                        runCatching { Thread.sleep(800L) }
                    }
                }
            }
            throw (lastError ?: IllegalStateException("Failed to update yt-dlp."))
        }
    }

    suspend fun fetchMetadata(context: Context, url: String): VideoMetadata = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        try {
            fetchMetadataInternal(url)
        } catch (firstError: Throwable) {
            if (shouldAutoUpdateAndRetry(firstError)) {
                val updated = runCatching { updateEngine(context) }.isSuccess
                if (updated) {
                    return@withContext fetchMetadataInternal(url)
                }
            }
            throw firstError
        }
    }

    private fun fetchMetadataInternal(url: String): VideoMetadata {
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--skip-download")
            addOption("--socket-timeout", "15")
            addOption("--retries", "3")
        }
        val info = YoutubeDL.getInstance().getInfo(request)
        return mapVideoInfo(url, info)
    }

    /**
     * Executes a video or MP3 download into [tempOutputDir] and returns the resulting file.
     */
    suspend fun downloadToTempDir(
        context: Context,
        url: String,
        formatOption: MediaFormatOption,
        tempOutputDir: File,
        processId: String,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ): File = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        try {
            downloadToTempDirInternal(url, formatOption, tempOutputDir, processId, onProgress)
        } catch (firstError: Throwable) {
            if (shouldAutoUpdateAndRetry(firstError)) {
                val updated = runCatching { updateEngine(context) }.isSuccess
                if (updated) {
                    return@withContext downloadToTempDirInternal(
                        url,
                        formatOption,
                        tempOutputDir,
                        processId,
                        onProgress
                    )
                }
            }
            throw firstError
        }
    }

    private fun downloadToTempDirInternal(
        url: String,
        formatOption: MediaFormatOption,
        tempOutputDir: File,
        processId: String,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ): File {
        if (!tempOutputDir.exists()) {
            tempOutputDir.mkdirs()
        }

        val outputTemplate = File(tempOutputDir, "%(title).80s.%(ext)s").absolutePath
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("--restrict-filenames")
            addOption("--socket-timeout", "15")
            addOption("--retries", "3")
            addOption("--fragment-retries", "3")
            addOption("--concurrent-fragments", "4")
            addOption("--buffer-size", "64K")
            addOption("--http-chunk-size", "10M")
            addOption("-o", outputTemplate)

            when (formatOption.category) {
                FormatCategory.VIDEO -> {
                    addOption("-f", formatOption.formatSelector)
                    addOption("--merge-output-format", "mp4")
                }
                FormatCategory.MP3 -> {
                    addOption("-f", formatOption.formatSelector)
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    val kbps = formatOption.audioBitrateKbps ?: 192
                    addOption("--audio-quality", "${kbps}K")
                    addOption("--embed-thumbnail")
                    addOption("--add-metadata")
                }
                FormatCategory.IMAGE -> {
                    // Direct image downloads are handled by PinterestEngine
                    addOption("-f", "best")
                }
            }
        }

        var lastEmitTimeMs = 0L
        var lastEmittedProgress = -1
        YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
            val safeLine = line ?: ""
            val isImportantLine = safeLine.contains("[ExtractAudio]", ignoreCase = true) ||
                safeLine.contains("[Merger]", ignoreCase = true) ||
                safeLine.contains("[ffmpeg]", ignoreCase = true)
            val now = System.currentTimeMillis()
            val intProgress = progress.toInt()
            val shouldEmit = isImportantLine ||
                progress >= 100f ||
                (intProgress != lastEmittedProgress && (now - lastEmitTimeMs) >= PROGRESS_EMIT_INTERVAL_MS)

            if (shouldEmit) {
                lastEmitTimeMs = now
                lastEmittedProgress = intProgress
                onProgress(progress, etaInSeconds, safeLine)
            }
        }

        val producedFiles = tempOutputDir.listFiles()
            ?.filter { file ->
                file.isFile &&
                    file.length() > 0L &&
                    !file.name.endsWith(".part", ignoreCase = true) &&
                    !file.name.endsWith(".ytdl", ignoreCase = true) &&
                    !file.name.endsWith(".temp", ignoreCase = true) &&
                    !file.name.endsWith(".aria2", ignoreCase = true)
            }
            ?.sortedByDescending { it.length() }
            .orEmpty()

        return producedFiles.firstOrNull()
            ?: error("Download completed but no complete output file was created.")
    }

    internal fun shouldAutoUpdateAndRetry(error: Throwable): Boolean {
        if (!updateSucceededThisSession) return true
        val message = error.message.orEmpty().lowercase()
        return message.contains("nsig") ||
            message.contains("signature") ||
            message.contains("403") ||
            message.contains("forbidden") ||
            message.contains("unsupported url") ||
            message.contains("unable to extract") ||
            message.contains("update") ||
            message.contains("requested format is not available")
    }

    fun cancelProcess(processId: String) {
        runCatching {
            YoutubeDL.getInstance().destroyProcessById(processId)
        }
    }

    internal data class RawFormat(
        val formatId: String?,
        val ext: String?,
        val width: Int,
        val height: Int,
        val fps: Int,
        val tbr: Double,
        val vcodec: String?,
        val acodec: String?,
        val fileSize: Long,
        val fileSizeApproximate: Long
    )

    internal fun mapVideoInfo(originalUrl: String, info: VideoInfo): VideoMetadata {
        val rawFormats = info.formats.orEmpty().map { f ->
            RawFormat(
                formatId = f.formatId,
                ext = f.ext,
                width = f.width,
                height = f.height,
                fps = f.fps,
                tbr = f.tbr?.toDouble() ?: 0.0,
                vcodec = f.vcodec,
                acodec = f.acodec,
                fileSize = f.fileSize,
                fileSizeApproximate = f.fileSizeApproximate
            )
        }
        val durationSec = info.duration.toLong().coerceAtLeast(0L)

        val videoFormats = buildVideoOptions(rawFormats, durationSec)
        val mp3Formats = buildMp3Options(rawFormats, durationSec)

        return VideoMetadata(
            originalUrl = info.webpageUrl?.takeIf { it.isNotBlank() } ?: originalUrl,
            title = info.title?.takeIf { it.isNotBlank() } ?: "YouTube Video",
            uploader = info.uploader?.takeIf { it.isNotBlank() } ?: "Unknown Channel",
            durationSeconds = durationSec,
            thumbnailUrl = info.thumbnail?.takeIf { it.isNotBlank() },
            videoFormats = videoFormats,
            mp3Formats = mp3Formats
        )
    }

    internal fun buildVideoOptions(
        rawFormats: List<RawFormat>,
        durationSeconds: Long
    ): List<MediaFormatOption> {
        val bestAudioSize = rawFormats
            .filter { hasAudio(it) && !hasVideo(it) }
            .maxOfOrNull { estimateFormatBytes(it, durationSeconds) ?: 0L }
            ?.takeIf { it > 0L }

        val validVideoStreams = rawFormats.filter { format ->
            hasVideo(format) &&
                !format.formatId.isNullOrBlank() &&
                format.height > 0 &&
                !format.ext.equals("mhtml", ignoreCase = true)
        }

        // Group by resolution height and pick the cleanest stream per height (prefer mp4/avc or highest bitrate)
        val bestPerHeight = validVideoStreams
            .groupBy { it.height }
            .mapNotNull { (height, candidates) ->
                val chosen = candidates.maxWithOrNull(
                    compareBy<RawFormat>(
                        { it.ext.equals("mp4", ignoreCase = true) },
                        { hasAudio(it) },
                        { it.fps },
                        { it.tbr }
                    )
                ) ?: return@mapNotNull null

                val formatId = chosen.formatId ?: return@mapNotNull null
                val muxed = hasAudio(chosen)
                val selector = if (muxed) {
                    formatId
                } else {
                    "$formatId+bestaudio[ext=m4a]/$formatId+bestaudio/best"
                }

                val videoBytes = estimateFormatBytes(chosen, durationSeconds)
                val totalEstimatedBytes = when {
                    videoBytes == null -> null
                    muxed -> videoBytes
                    bestAudioSize != null -> videoBytes + bestAudioSize
                    else -> videoBytes
                }

                val fpsVal = chosen.fps.takeIf { it > 30 }
                val resLabel = if (chosen.width > 0 && height > 0) {
                    "${chosen.width}×$height"
                } else {
                    "${height}p"
                }

                val qualityBadge = when {
                    height >= 2160 -> "4K"
                    height >= 1440 -> "2K"
                    height >= 1080 -> "Full HD"
                    height >= 720 -> "HD"
                    else -> null
                }

                val vcodecShort = simplifyCodec(chosen.vcodec)
                val codecDesc = if (muxed) {
                    "$vcodecShort • Audio included"
                } else {
                    "$vcodecShort + Audio (MP4)"
                }

                MediaFormatOption(
                    id = "video_${height}_$formatId",
                    category = FormatCategory.VIDEO,
                    formatSelector = selector,
                    displayQuality = "${height}p",
                    containerExt = "MP4",
                    resolutionLabel = resLabel,
                    height = height,
                    fps = fpsVal,
                    codecSummary = codecDesc,
                    estimatedBytes = totalEstimatedBytes,
                    isMuxedSource = muxed,
                    badgeText = qualityBadge
                )
            }
            .sortedByDescending { it.height ?: 0 }

        if (bestPerHeight.isNotEmpty()) return bestPerHeight

        // Fallback if yt-dlp returned only generic/single format
        return listOf(
            MediaFormatOption(
                id = "video_best_fallback",
                category = FormatCategory.VIDEO,
                formatSelector = "bestvideo+bestaudio/best",
                displayQuality = "Best Available",
                containerExt = "MP4",
                codecSummary = "Best Video + Audio",
                estimatedBytes = null,
                badgeText = "Auto"
            )
        )
    }

    internal fun buildMp3Options(
        rawFormats: List<RawFormat>,
        durationSeconds: Long
    ): List<MediaFormatOption> {
        val bestAudioSelector = if (rawFormats.any { hasAudio(it) && !hasVideo(it) }) {
            "bestaudio/best"
        } else {
            "bestaudio/best"
        }

        val presets = listOf(
            Triple(320, "320 kbps", "Studio / Best"),
            Triple(192, "192 kbps", "High Quality"),
            Triple(128, "128 kbps", "Standard"),
            Triple(64, "64 kbps", "Compact")
        )

        return presets.map { (kbps, label, badge) ->
            val estimatedBytes = if (durationSeconds > 0L) {
                (durationSeconds * kbps * 1000L) / 8L
            } else {
                null
            }
            MediaFormatOption(
                id = "mp3_${kbps}k",
                category = FormatCategory.MP3,
                formatSelector = bestAudioSelector,
                displayQuality = label,
                containerExt = "MP3",
                codecSummary = "MP3 Audio (FFmpeg)",
                estimatedBytes = estimatedBytes,
                audioBitrateKbps = kbps,
                badgeText = badge
            )
        }
    }

    private fun hasVideo(format: RawFormat): Boolean {
        val vcodec = format.vcodec
        return !vcodec.isNullOrBlank() && !vcodec.equals("none", ignoreCase = true)
    }

    private fun hasAudio(format: RawFormat): Boolean {
        val acodec = format.acodec
        return !acodec.isNullOrBlank() && !acodec.equals("none", ignoreCase = true)
    }

    private fun estimateFormatBytes(format: RawFormat, durationSeconds: Long): Long? {
        val exact = format.fileSize
        if (exact > 0L) return exact
        val approx = format.fileSizeApproximate
        if (approx > 0L) return approx
        val tbr = format.tbr
        if (tbr > 0.0 && durationSeconds > 0L) {
            return ((tbr * 1000.0 / 8.0) * durationSeconds).toLong()
        }
        return null
    }

    private fun simplifyCodec(codec: String?): String {
        val c = codec?.lowercase().orEmpty()
        return when {
            c.startsWith("avc1") || c.contains("h264") -> "H.264"
            c.startsWith("vp9") || c.startsWith("vp09") -> "VP9"
            c.startsWith("av01") -> "AV1"
            c.startsWith("hev1") || c.startsWith("hvc1") -> "HEVC"
            c.isBlank() -> "Video"
            else -> c.substringBefore('.').uppercase()
        }
    }
}
