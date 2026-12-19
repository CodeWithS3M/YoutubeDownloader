package com.example.youtubedownloader

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.youtubedownloader.domain.DownloadTask
import com.example.youtubedownloader.domain.MediaFormatOption
import com.example.youtubedownloader.ui.DownloaderScreen
import com.example.youtubedownloader.ui.DownloaderViewModel
import com.example.youtubedownloader.ui.theme.YoutubeDownloaderTheme

class MainActivity : ComponentActivity() {

    private val viewModel: DownloaderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null) {
            processShareIntent(intent)
        }

        setContent {
            val isDarkTheme = isSystemInDarkTheme()
            DisposableEffect(isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { isDarkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { isDarkTheme }
                )
                onDispose {}
            }

            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            var pendingDownloadFormat by remember { mutableStateOf<MediaFormatOption?>(null) }

            val folderPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree()
            ) { uri: Uri? ->
                if (uri != null) {
                    viewModel.onFolderSelected(uri)
                }
            }

            val legacyWritePermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { _ ->
                pendingDownloadFormat?.let { option ->
                    pendingDownloadFormat = null
                    viewModel.startDownload(option)
                }
            }

            YoutubeDownloaderTheme(darkTheme = isDarkTheme) {
                DownloaderScreen(
                    state = uiState,
                    onSelectPlatform = viewModel::selectPlatform,
                    onUrlInputChanged = viewModel::onUrlInputChanged,
                    onPasteClicked = viewModel::onPasteFromClipboard,
                    onFetchClicked = { viewModel.fetchFormats() },
                    onClearUrlClicked = viewModel::clearUrl,
                    onSelectCategory = viewModel::selectCategory,
                    onPickFolderClicked = { folderPickerLauncher.launch(null) },
                    onResetFolderClicked = viewModel::onResetFolderToDefault,
                    onDownloadFormatClicked = { option ->
                        val needsLegacyPermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                            uiState.folderConfig.isDefaultDownloads &&
                            ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.WRITE_EXTERNAL_STORAGE
                            ) != PackageManager.PERMISSION_GRANTED

                        if (needsLegacyPermission) {
                            pendingDownloadFormat = option
                            legacyWritePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else {
                            viewModel.startDownload(option)
                        }
                    },
                    onCancelDownloadClicked = viewModel::cancelDownload,
                    onRetryDownloadClicked = viewModel::retryDownload,
                    onOpenDownloadedFile = ::openDownloadedFile,
                    onRemoveDownloadClicked = viewModel::removeDownload,
                    onSelectDestination = viewModel::selectDestination,
                    onUpdateEngineClicked = viewModel::updateExtractorEngine,
                    onSnackbarShown = viewModel::clearSnackbar
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        processShareIntent(intent)
    }

    private fun processShareIntent(incomingIntent: Intent?) {
        if (incomingIntent == null) return
        if (incomingIntent.action == Intent.ACTION_SEND &&
            incomingIntent.type?.startsWith("text/") == true
        ) {
            val sharedText = incomingIntent.getStringExtra(Intent.EXTRA_TEXT)
                ?: incomingIntent.getStringExtra(Intent.EXTRA_SUBJECT)
            viewModel.handleSharedText(sharedText)
        }
    }

    private fun openDownloadedFile(task: DownloadTask) {
        val uriString = task.savedUri ?: return
        val fileUri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri, task.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val started = runCatching {
            startActivity(Intent.createChooser(viewIntent, "Open with"))
            true
        }.getOrDefault(false)

        if (!started) {
            Toast.makeText(this, "No compatible player app found.", Toast.LENGTH_SHORT).show()
        }
    }
}
