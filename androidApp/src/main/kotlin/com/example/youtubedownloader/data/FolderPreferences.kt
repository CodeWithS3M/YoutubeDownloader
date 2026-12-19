package com.example.youtubedownloader.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.youtubedownloader.domain.DownloadFolderConfig

/**
 * Persists the user's chosen download destination folder (custom SAF tree URI or default Downloads).
 */
class FolderPreferences(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadFolderConfig(): DownloadFolderConfig {
        val uriString = prefs.getString(KEY_TREE_URI, null) ?: return DownloadFolderConfig()
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return resetToDefault()

        val hasPermission = appContext.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
        val doc = runCatching { DocumentFile.fromTreeUri(appContext, uri) }.getOrNull()
        if (!hasPermission || doc == null || !doc.exists() || !doc.canWrite()) {
            return resetToDefault()
        }

        val name = prefs.getString(KEY_DISPLAY_NAME, null)
            ?.takeIf { it.isNotBlank() }
            ?: resolveFolderDisplayName(uri)
        return DownloadFolderConfig(
            customTreeUri = uriString,
            displayName = name
        )
    }

    fun saveCustomFolder(treeUri: Uri): DownloadFolderConfig {
        val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(treeUri, takeFlags)
        }
        val displayName = resolveFolderDisplayName(treeUri)
        prefs.edit()
            .putString(KEY_TREE_URI, treeUri.toString())
            .putString(KEY_DISPLAY_NAME, displayName)
            .apply()
        return DownloadFolderConfig(
            customTreeUri = treeUri.toString(),
            displayName = displayName
        )
    }

    fun resetToDefault(): DownloadFolderConfig {
        prefs.edit()
            .remove(KEY_TREE_URI)
            .remove(KEY_DISPLAY_NAME)
            .apply()
        return DownloadFolderConfig()
    }

    private fun resolveFolderDisplayName(treeUri: Uri): String {
        val docName = runCatching {
            DocumentFile.fromTreeUri(appContext, treeUri)?.name
        }.getOrNull()
        if (!docName.isNullOrBlank()) return docName

        val lastSegment = treeUri.lastPathSegment ?: return "Selected Folder"
        return lastSegment.substringAfter(':', lastSegment).ifBlank { "Selected Folder" }
    }

    private companion object {
        const val PREFS_NAME = "youtube_downloader_folder_prefs"
        const val KEY_TREE_URI = "custom_tree_uri"
        const val KEY_DISPLAY_NAME = "custom_folder_display_name"
    }
}
