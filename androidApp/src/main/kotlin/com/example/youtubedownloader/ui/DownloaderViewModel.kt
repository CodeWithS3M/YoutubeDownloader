package com.example.youtubedownloader.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.youtubedownloader.data.FileStorageManager
import com.example.youtubedownloader.data.FolderPreferences
import com.example.youtubedownloader.data.InstagramEngine
import com.example.youtubedownloader.data.PinterestEngine
import com.example.youtubedownloader.data.YoutubeDlEngine
import com.example.youtubedownloader.domain.DownloadFolderConfig
import com.example.youtubedownloader.domain.DownloadStatus
import com.example.youtubedownloader.domain.DownloadTask
import com.example.youtubedownloader.domain.DownloaderPlatform
import com.example.youtubedownloader.domain.FormatCategory
import com.example.youtubedownloader.domain.MediaFormatOption
import com.example.youtubedownloader.domain.UrlParser
import com.example.youtubedownloader.domain.VideoMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import kotlin.math.abs

enum class MainDestination {
    FORMATS,
    DOWNLOADS
}

data class DownloaderUiState(
    val selectedPlatform: DownloaderPlatform = DownloaderPlatform.YOUTUBE,
    val urlInput: String = "",
    val isFetchingFormats: Boolean = false,
    val fetchError: String? = null,
    val videoMetadata: VideoMetadata? = null,
    val selectedCategory: FormatCategory = FormatCategory.VIDEO,
    val folderConfig: DownloadFolderConfig = DownloadFolderConfig(),
    val downloads: List<DownloadTask> = emptyList(),
    val activeDestination: MainDestination = MainDestination.FORMATS,
    val isUpdatingEngine: Boolean = false,
    val snackbarMessage: String? = null
)

class DownloaderViewModel(application: Application) : AndroidViewModel(application) {

    private val folderPreferences = FolderPreferences(application)
    private val _uiState = MutableStateFlow(
        DownloaderUiState(folderConfig = folderPreferences.loadFolderConfig())
    )
    val uiState: StateFlow<DownloaderUiState> = _uiState.asStateFlow()

    private var fetchJob: Job? = null
    private val downloadJobs = mutableMapOf<String, Job>()
    private var lastFetchedUrl: String? = null

    fun selectDestination(destination: MainDestination) {
        _uiState.update { it.copy(activeDestination = destination) }
    }

    fun selectPlatform(platform: DownloaderPlatform) {
        if (_uiState.value.selectedPlatform == platform) return
        fetchJob?.cancel()
        lastFetchedUrl = null
        _uiState.update {
            it.copy(
                selectedPlatform = platform,
                urlInput = "",
                isFetchingFormats = false,
                fetchError = null,
                videoMetadata = null,
                selectedCategory = if (platform == DownloaderPlatform.PINTEREST) {
                    FormatCategory.IMAGE
                } else {
                    FormatCategory.VIDEO
                }
            )
        }
    }

    fun selectCategory(category: FormatCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun onUrlInputChanged(newValue: String) {
        val previous = _uiState.value.urlInput
        _uiState.update { it.copy(urlInput = newValue, fetchError = null) }

        // Detect paste into the search field (multi-character insertion containing a valid URL)
        val looksLikePaste = abs(newValue.length - previous.length) >= 6
        val extracted = UrlParser.extractFirstUrl(newValue)
        if (looksLikePaste &&
            extracted != null &&
            UrlParser.isSupportedHttpUrl(extracted) &&
            extracted != lastFetchedUrl
        ) {
            fetchFormats(extracted)
        }
    }

    fun onPasteFromClipboard(clipboardText: String?) {
        if (clipboardText.isNullOrBlank()) {
            _uiState.update { it.copy(snackbarMessage = "Clipboard is empty") }
            return
        }
        val extracted = UrlParser.extractFirstUrl(clipboardText)
        if (extracted != null && UrlParser.isSupportedHttpUrl(extracted)) {
            _uiState.update {
                it.copy(
                    urlInput = extracted,
                    fetchError = null,
                    activeDestination = MainDestination.FORMATS
                )
            }
            fetchFormats(extracted)
        } else {
            _uiState.update {
                it.copy(
                    urlInput = clipboardText.trim(),
                    fetchError = "Clipboard text does not contain a valid video URL."
                )
            }
        }
    }

    fun handleSharedText(sharedText: String?) {
        val extracted = UrlParser.extractFirstUrl(sharedText)
        if (extracted != null && UrlParser.isSupportedHttpUrl(extracted)) {
            _uiState.update {
                it.copy(
                    urlInput = extracted,
                    fetchError = null,
                    activeDestination = MainDestination.FORMATS
                )
            }
            fetchFormats(extracted)
        } else if (!sharedText.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    urlInput = sharedText.trim(),
                    fetchError = "Shared content did not contain a valid video URL.",
                    activeDestination = MainDestination.FORMATS
                )
            }
        }
    }

    fun clearUrl() {
        fetchJob?.cancel()
        lastFetchedUrl = null
        _uiState.update {
            it.copy(
                urlInput = "",
                isFetchingFormats = false,
                fetchError = null,
                videoMetadata = null
            )
        }
    }

    fun fetchFormats(overrideUrl: String? = null) {
        val raw = overrideUrl ?: _uiState.value.urlInput
        val extracted = UrlParser.extractFirstUrl(raw)
        if (extracted == null || !UrlParser.isSupportedHttpUrl(extracted)) {
            val platformLabel = _uiState.value.selectedPlatform.label
            _uiState.update {
                it.copy(
                    isFetchingFormats = false,
                    fetchError = "Please paste or enter a valid $platformLabel URL."
                )
            }
            return
        }

        val resolvedPlatform = UrlParser.detectPlatform(extracted) ?: _uiState.value.selectedPlatform
        lastFetchedUrl = extracted
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedPlatform = resolvedPlatform,
                    urlInput = extracted,
                    isFetchingFormats = true,
                    fetchError = null
                )
            }
            try {
                val metadata = when (resolvedPlatform) {
                    DownloaderPlatform.PINTEREST ->
                        PinterestEngine.fetchPinMetadata(getApplication(), extracted)
                    DownloaderPlatform.INSTAGRAM ->
                        InstagramEngine.fetchPostMetadata(getApplication(), extracted)
                    DownloaderPlatform.YOUTUBE ->
                        YoutubeDlEngine.fetchMetadata(getApplication(), extracted)
                }
                val defaultCategory = metadata.availableCategories().firstOrNull()
                    ?: FormatCategory.VIDEO
                _uiState.update {
                    it.copy(
                        isFetchingFormats = false,
                        videoMetadata = metadata,
                        selectedCategory = defaultCategory,
                        fetchError = null
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val msg = t.message?.takeIf { it.isNotBlank() }
                    ?: "Failed to fetch formats. Check the URL or your connection."
                _uiState.update {
                    it.copy(
                        isFetchingFormats = false,
                        fetchError = msg
                    )
                }
            }
        }
    }

    fun onFolderSelected(treeUri: Uri) {
        val updated = folderPreferences.saveCustomFolder(treeUri)
        _uiState.update {
            it.copy(
                folderConfig = updated,
                snackbarMessage = "Save folder set to ${updated.displayName}"
            )
        }
    }

    fun onResetFolderToDefault() {
        val updated = folderPreferences.resetToDefault()
        _uiState.update {
            it.copy(
                folderConfig = updated,
                snackbarMessage = "Save folder reset to ${updated.displayName}"
            )
        }
    }

    fun updateExtractorEngine() {
        if (_uiState.value.isUpdatingEngine) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingEngine = true) }
            try {
                val status = YoutubeDlEngine.updateEngine(getApplication())
                val version = YoutubeDlEngine.installedVersion(getApplication())
                val versionSuffix = if (!version.isNullOrBlank()) " ($version)" else ""
                val msg = if (status == "DONE") {
                    "Extractor updated to latest version$versionSuffix"
                } else {
                    "Extractor is already up to date$versionSuffix"
                }
                _uiState.update { it.copy(isUpdatingEngine = false, snackbarMessage = msg) }
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isUpdatingEngine = false,
                        snackbarMessage = "Update failed: ${t.message ?: "Unknown error"}"
                    )
                }
            }
        }
    }

    fun startDownload(formatOption: MediaFormatOption) {
        val metadata = _uiState.value.videoMetadata ?: return
        val folderConfig = _uiState.value.folderConfig
        val taskId = UUID.randomUUID().toString()
        val mimeType = when (formatOption.category) {
            FormatCategory.MP3 -> "audio/mpeg"
            FormatCategory.IMAGE -> when (formatOption.containerExt.lowercase()) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                else -> "image/jpeg"
            }
            FormatCategory.VIDEO -> "video/mp4"
        }

        val task = DownloadTask(
            id = taskId,
            title = metadata.title,
            thumbnailUrl = metadata.thumbnailUrl,
            formatOption = formatOption,
            sourceUrl = metadata.originalUrl,
            targetFolderName = folderConfig.displayName,
            progress = 0f,
            status = DownloadStatus.QUEUED,
            statusMessage = "Starting download...",
            mimeType = mimeType
        )

        _uiState.update {
            it.copy(
                downloads = listOf(task) + it.downloads,
                snackbarMessage = "Started ${formatOption.containerExt} (${formatOption.displayQuality}) download"
            )
        }

        launchDownloadTask(task, folderConfig)
    }

    fun retryDownload(taskId: String) {
        val existing = _uiState.value.downloads.firstOrNull { it.id == taskId } ?: return
        val folderConfig = _uiState.value.folderConfig
        val refreshed = existing.copy(
            progress = 0f,
            etaSeconds = null,
            status = DownloadStatus.QUEUED,
            statusMessage = "Retrying download...",
            targetFolderName = folderConfig.displayName,
            errorMessage = null,
            savedUri = null,
            savedFileName = null
        )
        updateTask(taskId) { refreshed }
        launchDownloadTask(refreshed, folderConfig)
    }

    fun cancelDownload(taskId: String) {
        YoutubeDlEngine.cancelProcess(taskId)
        downloadJobs[taskId]?.cancel()
        downloadJobs.remove(taskId)
        updateTask(taskId) {
            it.copy(
                status = DownloadStatus.CANCELLED,
                statusMessage = "Cancelled",
                etaSeconds = null
            )
        }
    }

    fun removeDownload(taskId: String) {
        if (_uiState.value.downloads.firstOrNull { it.id == taskId }?.isActive == true) {
            cancelDownload(taskId)
        }
        _uiState.update { state ->
            state.copy(downloads = state.downloads.filterNot { it.id == taskId })
        }
    }

    private fun launchDownloadTask(
        task: DownloadTask,
        folderConfig: DownloadFolderConfig
    ) {
        val appContext = getApplication<Application>()
        val tempDir = File(appContext.cacheDir, "ytdl_temp/${task.id}")

        val job = viewModelScope.launch {
            try {
                updateTask(task.id) {
                    it.copy(
                        status = DownloadStatus.DOWNLOADING,
                        statusMessage = "Downloading ${task.formatOption.displayQuality}..."
                    )
                }

                val directUrl = task.formatOption.directDownloadUrl
                val tempFile = if (directUrl != null) {
                    val onDirectProgress: (Float) -> Unit = { progress ->
                        updateTask(task.id) { current ->
                            if (current.status == DownloadStatus.CANCELLED) return@updateTask current
                            val intPct = progress.toInt()
                            if (current.status == DownloadStatus.DOWNLOADING && current.progress.toInt() == intPct) {
                                return@updateTask current
                            }
                            current.copy(
                                status = DownloadStatus.DOWNLOADING,
                                progress = progress,
                                statusMessage = "Downloading $intPct%"
                            )
                        }
                    }
                    if (UrlParser.isInstagramUrl(task.sourceUrl)) {
                        InstagramEngine.downloadDirectMedia(
                            mediaUrl = directUrl,
                            tempOutputDir = tempDir,
                            preferredExt = task.formatOption.containerExt,
                            onProgress = onDirectProgress
                        )
                    } else {
                        PinterestEngine.downloadDirectMedia(
                            mediaUrl = directUrl,
                            tempOutputDir = tempDir,
                            preferredExt = task.formatOption.containerExt,
                            onProgress = onDirectProgress
                        )
                    }
                } else {
                    YoutubeDlEngine.downloadToTempDir(
                        context = appContext,
                        url = task.sourceUrl,
                        formatOption = task.formatOption,
                        tempOutputDir = tempDir,
                        processId = task.id
                    ) { progress, etaSeconds, line ->
                        val normalizedProgress = if (progress >= 0f) progress.coerceIn(0f, 100f) else -1f
                        val isPostProcessing = line.contains("[ExtractAudio]", ignoreCase = true) ||
                            line.contains("[Merger]", ignoreCase = true) ||
                            line.contains("[ffmpeg]", ignoreCase = true)

                        updateTask(task.id) { current ->
                            if (current.status == DownloadStatus.CANCELLED) return@updateTask current
                            val nextStatus = if (isPostProcessing) {
                                DownloadStatus.CONVERTING
                            } else {
                                DownloadStatus.DOWNLOADING
                            }
                            val nextMessage = when {
                                isPostProcessing && task.formatOption.category == FormatCategory.MP3 ->
                                    "Converting to MP3..."
                                isPostProcessing ->
                                    "Merging video & audio..."
                                normalizedProgress >= 0f ->
                                    "Downloading ${normalizedProgress.toInt()}%"
                                else ->
                                    "Downloading..."
                            }
                            val nextProgress = if (normalizedProgress >= 0f) normalizedProgress else current.progress
                            val nextEta = etaSeconds.takeIf { it > 0L }
                            if (current.status == nextStatus &&
                                current.progress.toInt() == nextProgress.toInt() &&
                                current.etaSeconds == nextEta &&
                                current.statusMessage == nextMessage
                            ) {
                                return@updateTask current
                            }
                            current.copy(
                                status = nextStatus,
                                progress = nextProgress,
                                etaSeconds = nextEta,
                                statusMessage = nextMessage
                            )
                        }
                    }
                }

                updateTask(task.id) {
                    it.copy(
                        status = DownloadStatus.SAVING,
                        progress = 100f,
                        etaSeconds = null,
                        statusMessage = "Saving to ${folderConfig.displayName}..."
                    )
                }

                val saved = FileStorageManager.saveTempFileToDestination(
                    context = appContext,
                    tempFile = tempFile,
                    preferredTitle = task.title,
                    category = task.formatOption.category,
                    folderConfig = folderConfig
                )

                updateTask(task.id) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        progress = 100f,
                        etaSeconds = null,
                        statusMessage = "Saved to ${folderConfig.displayName}",
                        savedUri = saved.uriString,
                        savedFileName = saved.fileName,
                        mimeType = saved.mimeType
                    )
                }
            } catch (ce: CancellationException) {
                updateTask(task.id) {
                    if (it.status == DownloadStatus.CANCELLED) it
                    else it.copy(status = DownloadStatus.CANCELLED, statusMessage = "Cancelled")
                }
                throw ce
            } catch (t: Throwable) {
                val msg = t.message?.takeIf { it.isNotBlank() } ?: "Download failed"
                updateTask(task.id) {
                    if (it.status == DownloadStatus.CANCELLED) it
                    else it.copy(
                        status = DownloadStatus.FAILED,
                        etaSeconds = null,
                        statusMessage = "Failed",
                        errorMessage = msg
                    )
                }
            } finally {
                downloadJobs.remove(task.id)
                runCatching { tempDir.deleteRecursively() }
            }
        }
        downloadJobs[task.id] = job
    }

    private fun updateTask(taskId: String, transform: (DownloadTask) -> DownloadTask) {
        _uiState.update { state ->
            state.copy(
                downloads = state.downloads.map { task ->
                    if (task.id == taskId) transform(task) else task
                }
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        downloadJobs.keys.toList().forEach { YoutubeDlEngine.cancelProcess(it) }
    }
}
