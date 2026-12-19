package com.example.youtubedownloader.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderSpecial
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.youtubedownloader.domain.DownloadFolderConfig
import com.example.youtubedownloader.domain.DownloadStatus
import com.example.youtubedownloader.domain.DownloadTask
import com.example.youtubedownloader.domain.DownloaderPlatform
import com.example.youtubedownloader.domain.FormatCategory
import com.example.youtubedownloader.domain.MediaFormatOption
import com.example.youtubedownloader.domain.VideoMetadata
import com.example.youtubedownloader.ui.components.DownloadTaskCard
import com.example.youtubedownloader.ui.components.FolderSelectorCard
import com.example.youtubedownloader.ui.components.FormatCategorySwitcher
import com.example.youtubedownloader.ui.components.FormatOptionCard
import com.example.youtubedownloader.ui.components.PlatformToggleRow
import com.example.youtubedownloader.ui.components.VideoHeaderCard
import com.example.youtubedownloader.ui.theme.YoutubeDownloaderTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloaderScreen(
    state: DownloaderUiState,
    onSelectPlatform: (DownloaderPlatform) -> Unit,
    onUrlInputChanged: (String) -> Unit,
    onPasteClicked: (String?) -> Unit,
    onFetchClicked: () -> Unit,
    onClearUrlClicked: () -> Unit,
    onSelectCategory: (FormatCategory) -> Unit,
    onPickFolderClicked: () -> Unit,
    onResetFolderClicked: () -> Unit,
    onDownloadFormatClicked: (MediaFormatOption) -> Unit,
    onCancelDownloadClicked: (String) -> Unit,
    onRetryDownloadClicked: (String) -> Unit,
    onOpenDownloadedFile: (DownloadTask) -> Unit,
    onRemoveDownloadClicked: (String) -> Unit,
    onSelectDestination: (MainDestination) -> Unit,
    onUpdateEngineClicked: () -> Unit,
    onSnackbarShown: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        onSnackbarShown()
    }

    val activeDownloadCount = remember(state.downloads) {
        state.downloads.count { it.isActive }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Media Downloader",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${state.selectedPlatform.label} • ${state.folderConfig.displayName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    if (state.isUpdatingEngine) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 16.dp)
                                .size(22.dp),
                            strokeWidth = 2.5.dp
                        )
                    } else {
                        IconButton(onClick = onUpdateEngineClicked) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdateAlt,
                                contentDescription = "Update extractor engine"
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = state.activeDestination == MainDestination.FORMATS,
                    onClick = { onSelectDestination(MainDestination.FORMATS) },
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Formats"
                        )
                    },
                    label = { Text("Formats") }
                )
                NavigationBarItem(
                    selected = state.activeDestination == MainDestination.DOWNLOADS,
                    onClick = { onSelectDestination(MainDestination.DOWNLOADS) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (activeDownloadCount > 0) {
                                    Badge { Text(activeDownloadCount.toString()) }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = "Downloads"
                            )
                        }
                    },
                    label = { Text("Downloads") }
                )
            }
        }
    ) { innerPadding ->
        when (state.activeDestination) {
            MainDestination.FORMATS -> {
                FormatsContent(
                    state = state,
                    onSelectPlatform = onSelectPlatform,
                    onUrlInputChanged = onUrlInputChanged,
                    onPasteClicked = {
                        focusManager.clearFocus()
                        onPasteClicked(readClipboardText(context))
                    },
                    onFetchClicked = {
                        focusManager.clearFocus()
                        onFetchClicked()
                    },
                    onClearUrlClicked = onClearUrlClicked,
                    onSelectCategory = onSelectCategory,
                    onPickFolderClicked = onPickFolderClicked,
                    onResetFolderClicked = onResetFolderClicked,
                    onDownloadFormatClicked = onDownloadFormatClicked,
                    modifier = Modifier.padding(innerPadding)
                )
            }

            MainDestination.DOWNLOADS -> {
                DownloadsContent(
                    downloads = state.downloads,
                    folderConfig = state.folderConfig,
                    onPickFolderClicked = onPickFolderClicked,
                    onResetFolderClicked = onResetFolderClicked,
                    onCancelDownloadClicked = onCancelDownloadClicked,
                    onRetryDownloadClicked = onRetryDownloadClicked,
                    onOpenDownloadedFile = onOpenDownloadedFile,
                    onRemoveDownloadClicked = onRemoveDownloadClicked,
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }
    }
}

@Composable
private fun FormatsContent(
    state: DownloaderUiState,
    onSelectPlatform: (DownloaderPlatform) -> Unit,
    onUrlInputChanged: (String) -> Unit,
    onPasteClicked: () -> Unit,
    onFetchClicked: () -> Unit,
    onClearUrlClicked: () -> Unit,
    onSelectCategory: (FormatCategory) -> Unit,
    onPickFolderClicked: () -> Unit,
    onResetFolderClicked: () -> Unit,
    onDownloadFormatClicked: (MediaFormatOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val metadata = state.videoMetadata
    val displayedFormats = remember(metadata, state.selectedCategory) {
        metadata?.formatsFor(state.selectedCategory).orEmpty()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "platform_toggle") {
            PlatformToggleRow(
                selectedPlatform = state.selectedPlatform,
                onSelectPlatform = onSelectPlatform
            )
        }

        item(key = "search_card") {
            UrlSearchCard(
                selectedPlatform = state.selectedPlatform,
                urlInput = state.urlInput,
                isLoading = state.isFetchingFormats,
                onUrlInputChanged = onUrlInputChanged,
                onPasteClicked = onPasteClicked,
                onFetchClicked = onFetchClicked,
                onClearClicked = onClearUrlClicked
            )
        }

        item(key = "folder_card") {
            FolderSelectorCard(
                folderConfig = state.folderConfig,
                onPickFolder = onPickFolderClicked,
                onResetDefault = onResetFolderClicked
            )
        }

        if (state.isFetchingFormats) {
            item(key = "loading_state") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        Column {
                            Text(
                                text = when (state.selectedPlatform) {
                                    DownloaderPlatform.PINTEREST -> "Fetching Pinterest pin..."
                                    DownloaderPlatform.INSTAGRAM -> "Fetching Instagram post..."
                                    DownloaderPlatform.YOUTUBE -> "Fetching video formats..."
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = when (state.selectedPlatform) {
                                    DownloaderPlatform.PINTEREST -> "Extracting pin video & high-res image"
                                    DownloaderPlatform.INSTAGRAM -> "Extracting reel, video, image & audio"
                                    DownloaderPlatform.YOUTUBE -> "Extracting available Video and MP3 streams"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (!state.fetchError.isNullOrBlank()) {
            item(key = "error_state") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            text = state.fetchError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (metadata != null) {
            item(key = "video_header") {
                VideoHeaderCard(metadata = metadata)
            }

            item(key = "category_switcher") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FormatCategorySwitcher(
                        selectedCategory = state.selectedCategory,
                        availableCategories = metadata.availableCategories(),
                        videoCount = metadata.videoFormats.size,
                        imageCount = metadata.imageFormats.size,
                        mp3Count = metadata.mp3Formats.size,
                        onSelectCategory = onSelectCategory
                    )
                    Text(
                        text = when (state.selectedCategory) {
                            FormatCategory.VIDEO -> "MP4 video formats with audio included"
                            FormatCategory.IMAGE -> if (metadata.platform == DownloaderPlatform.INSTAGRAM) {
                                "High-resolution Instagram post image"
                            } else {
                                "High-resolution Pinterest pin image"
                            }
                            FormatCategory.MP3 -> "Extracted MP3 audio formats"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            items(
                items = displayedFormats,
                key = { it.id }
            ) { option ->
                val matchingTask = state.downloads.firstOrNull { task ->
                    task.sourceUrl == metadata.originalUrl && task.formatOption.id == option.id
                }
                FormatOptionCard(
                    option = option,
                    activeTask = matchingTask,
                    onDownloadClick = { onDownloadFormatClicked(option) }
                )
            }
        } else if (!state.isFetchingFormats && state.fetchError.isNullOrBlank()) {
            item(key = "idle_guide") {
                IdleInstructionsCard()
            }
        }
    }
}

@Composable
private fun UrlSearchCard(
    selectedPlatform: DownloaderPlatform,
    urlInput: String,
    isLoading: Boolean,
    onUrlInputChanged: (String) -> Unit,
    onPasteClicked: () -> Unit,
    onFetchClicked: () -> Unit,
    onClearClicked: () -> Unit
) {
    val placeholderText = when (selectedPlatform) {
        DownloaderPlatform.YOUTUBE -> "Paste YouTube video link here..."
        DownloaderPlatform.PINTEREST -> "Paste Pinterest pin link (pin.it or pinterest.com)..."
        DownloaderPlatform.INSTAGRAM -> "Paste Instagram reel or post link..."
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = urlInput,
                onValueChange = onUrlInputChanged,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(placeholderText) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = null
                    )
                },
                trailingIcon = {
                    AnimatedVisibility(visible = urlInput.isNotEmpty()) {
                        IconButton(onClick = onClearClicked) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear URL"
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Search
                ),
                keyboardActions = KeyboardActions(
                    onSearch = { onFetchClicked() }
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onPasteClicked,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Paste URL")
                }

                Button(
                    onClick = onFetchClicked,
                    enabled = urlInput.isNotBlank() && !isLoading,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Get Formats")
                }
            }
        }
    }
}

@Composable
private fun IdleInstructionsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Quick Guide",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            GuideRow(
                icon = Icons.Rounded.ContentPaste,
                title = "Copy & Paste Link",
                description = "Copy a YouTube, Pinterest, or Instagram URL and tap Paste URL to load formats automatically."
            )
            GuideRow(
                icon = Icons.Rounded.Share,
                title = "Share Directly from Apps",
                description = "Tap Share in YouTube, Pinterest, or Instagram and pick Media Downloader to auto-fetch."
            )
            GuideRow(
                icon = Icons.Rounded.Videocam,
                title = "Video, Image & MP3 Formats",
                description = "Download YouTube videos/MP3s, Pinterest pins, or Instagram reels, posts, and audio."
            )
            GuideRow(
                icon = Icons.Rounded.FolderSpecial,
                title = "Custom Folder or Default Downloads",
                description = "Saves to your Downloads folder by default, or select any custom folder."
            )
        }
    }
}

@Composable
private fun GuideRow(
    icon: ImageVector,
    title: String,
    description: String
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(36.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DownloadsContent(
    downloads: List<DownloadTask>,
    folderConfig: DownloadFolderConfig,
    onPickFolderClicked: () -> Unit,
    onResetFolderClicked: () -> Unit,
    onCancelDownloadClicked: (String) -> Unit,
    onRetryDownloadClicked: (String) -> Unit,
    onOpenDownloadedFile: (DownloadTask) -> Unit,
    onRemoveDownloadClicked: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "downloads_folder_card") {
            FolderSelectorCard(
                folderConfig = folderConfig,
                onPickFolder = onPickFolderClicked,
                onResetDefault = onResetFolderClicked
            )
        }

        if (downloads.isEmpty()) {
            item(key = "empty_downloads") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp, horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "No downloads yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Paste or share a YouTube video link in Formats to download Video or MP3 files.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(
                items = downloads,
                key = { it.id }
            ) { task ->
                DownloadTaskCard(
                    task = task,
                    onCancel = { onCancelDownloadClicked(task.id) },
                    onRetry = { onRetryDownloadClicked(task.id) },
                    onOpen = { onOpenDownloadedFile(task) },
                    onRemove = { onRemoveDownloadClicked(task.id) }
                )
            }
        }
    }
}

private fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}

private fun previewSampleState(): DownloaderUiState {
    val videoFormats = listOf(
        MediaFormatOption(
            id = "v1080",
            category = FormatCategory.VIDEO,
            formatSelector = "137+bestaudio",
            displayQuality = "1080p",
            containerExt = "MP4",
            resolutionLabel = "1920×1080",
            height = 1080,
            fps = 60,
            codecSummary = "H.264 + Audio (MP4)",
            estimatedBytes = 58_400_000L,
            badgeText = "Full HD"
        ),
        MediaFormatOption(
            id = "v720",
            category = FormatCategory.VIDEO,
            formatSelector = "22",
            displayQuality = "720p",
            containerExt = "MP4",
            resolutionLabel = "1280×720",
            height = 720,
            codecSummary = "H.264 • Audio included",
            estimatedBytes = 29_100_000L,
            isMuxedSource = true,
            badgeText = "HD"
        )
    )
    val mp3Formats = listOf(
        MediaFormatOption(
            id = "mp3_320k",
            category = FormatCategory.MP3,
            formatSelector = "bestaudio/best",
            displayQuality = "320 kbps",
            containerExt = "MP3",
            codecSummary = "MP3 Audio (FFmpeg)",
            estimatedBytes = 8_600_000L,
            audioBitrateKbps = 320,
            badgeText = "Studio / Best"
        )
    )
    return DownloaderUiState(
        urlInput = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
        videoMetadata = VideoMetadata(
            originalUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            title = "Building Modern Android UIs with Jetpack Compose & Material 3",
            uploader = "Android Developers",
            durationSeconds = 215L,
            thumbnailUrl = null,
            videoFormats = videoFormats,
            mp3Formats = mp3Formats
        ),
        downloads = listOf(
            DownloadTask(
                id = "dl_1",
                title = "Sample Track",
                thumbnailUrl = null,
                formatOption = mp3Formats.first(),
                sourceUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                targetFolderName = "Downloads (Default)",
                progress = 64f,
                etaSeconds = 12L,
                status = DownloadStatus.DOWNLOADING,
                statusMessage = "Downloading 64%"
            )
        )
    )
}

@Preview(name = "Downloader Light", showSystemUi = true)
@Preview(name = "Downloader Dark", showSystemUi = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DownloaderScreenPreview() {
    YoutubeDownloaderTheme(dynamicColor = false) {
        DownloaderScreen(
            state = previewSampleState(),
            onSelectPlatform = {},
            onUrlInputChanged = {},
            onPasteClicked = {},
            onFetchClicked = {},
            onClearUrlClicked = {},
            onSelectCategory = {},
            onPickFolderClicked = {},
            onResetFolderClicked = {},
            onDownloadFormatClicked = {},
            onCancelDownloadClicked = {},
            onRetryDownloadClicked = {},
            onOpenDownloadedFile = {},
            onRemoveDownloadClicked = {},
            onSelectDestination = {},
            onUpdateEngineClicked = {},
            onSnackbarShown = {}
        )
    }
}
