package com.example.youtubedownloader.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.example.youtubedownloader.domain.DownloadFolderConfig
import com.example.youtubedownloader.domain.FormatCategory
import com.example.youtubedownloader.domain.UrlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class SavedFileResult(
    val uriString: String,
    val fileName: String,
    val mimeType: String
)

/**
 * Saves downloaded media files either to the user-selected SAF directory or the system Downloads folder.
 */
object FileStorageManager {

    suspend fun saveTempFileToDestination(
        context: Context,
        tempFile: File,
        preferredTitle: String,
        category: FormatCategory,
        folderConfig: DownloadFolderConfig
    ): SavedFileResult = withContext(Dispatchers.IO) {
        val ext = tempFile.extension.lowercase().ifBlank {
            if (category == FormatCategory.MP3) "mp3" else "mp4"
        }
        val mimeType = resolveMimeType(ext, category)
        val safeBaseName = UrlParser.sanitizeFileName(preferredTitle)
        val desiredFileName = "$safeBaseName.$ext"

        val customTreeUri = folderConfig.customTreeUri
        if (customTreeUri != null) {
            saveToSafFolder(
                context = context,
                tempFile = tempFile,
                treeUri = Uri.parse(customTreeUri),
                desiredFileName = desiredFileName,
                mimeType = mimeType
            )
        } else {
            saveToDefaultDownloads(
                context = context,
                tempFile = tempFile,
                desiredFileName = desiredFileName,
                mimeType = mimeType
            )
        }
    }

    private fun saveToSafFolder(
        context: Context,
        tempFile: File,
        treeUri: Uri,
        desiredFileName: String,
        mimeType: String
    ): SavedFileResult {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("Selected folder is no longer accessible.")
        if (!rootDoc.canWrite()) {
            throw IOException("No write permission for the selected folder.")
        }

        val uniqueName = ensureUniqueSafFileName(rootDoc, desiredFileName)
        val targetDoc = rootDoc.createFile(mimeType, uniqueName)
            ?: throw IOException("Could not create file in selected folder.")

        context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
            tempFile.inputStream().use { input ->
                input.copyTo(out, bufferSize = 64 * 1024)
            }
        } ?: throw IOException("Failed to open output stream for selected folder.")

        return SavedFileResult(
            uriString = targetDoc.uri.toString(),
            fileName = targetDoc.name ?: uniqueName,
            mimeType = mimeType
        )
    }

    private fun saveToDefaultDownloads(
        context: Context,
        tempFile: File,
        desiredFileName: String,
        mimeType: String
    ): SavedFileResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, desiredFileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val itemUri = resolver.insert(collection, values)
                ?: throw IOException("Failed to create MediaStore entry in Downloads.")

            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    tempFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IOException("Failed to write to Downloads folder.")

                val publishValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(itemUri, publishValues, null, null)

                return SavedFileResult(
                    uriString = itemUri.toString(),
                    fileName = desiredFileName,
                    mimeType = mimeType
                )
            } catch (t: Throwable) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw t
            }
        } else {
            val hasLegacyWrite = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED

            val targetDir = if (hasLegacyWrite) {
                @Suppress("DEPRECATION")
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            } else {
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: File(context.filesDir, "Downloads")
            }
            if (!targetDir.exists()) targetDir.mkdirs()

            val targetFile = ensureUniqueLocalFile(targetDir, desiredFileName)
            tempFile.inputStream().use { input ->
                targetFile.outputStream().use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }

            MediaScannerConnection.scanFile(
                context,
                arrayOf(targetFile.absolutePath),
                arrayOf(mimeType),
                null
            )

            val contentUri = runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    targetFile
                )
            }.getOrElse { Uri.fromFile(targetFile) }

            return SavedFileResult(
                uriString = contentUri.toString(),
                fileName = targetFile.name,
                mimeType = mimeType
            )
        }
    }

    private fun ensureUniqueSafFileName(rootDoc: DocumentFile, desiredName: String): String {
        if (rootDoc.findFile(desiredName) == null) return desiredName
        val dotIndex = desiredName.lastIndexOf('.')
        val base = if (dotIndex > 0) desiredName.substring(0, dotIndex) else desiredName
        val ext = if (dotIndex > 0) desiredName.substring(dotIndex) else ""
        var counter = 1
        while (counter < 1000) {
            val candidate = "$base ($counter)$ext"
            if (rootDoc.findFile(candidate) == null) return candidate
            counter++
        }
        return "${base}_${System.currentTimeMillis()}$ext"
    }

    private fun ensureUniqueLocalFile(dir: File, desiredName: String): File {
        val initial = File(dir, desiredName)
        if (!initial.exists()) return initial
        val dotIndex = desiredName.lastIndexOf('.')
        val base = if (dotIndex > 0) desiredName.substring(0, dotIndex) else desiredName
        val ext = if (dotIndex > 0) desiredName.substring(dotIndex) else ""
        var counter = 1
        while (counter < 1000) {
            val candidate = File(dir, "$base ($counter)$ext")
            if (!candidate.exists()) return candidate
            counter++
        }
        return File(dir, "${base}_${System.currentTimeMillis()}$ext")
    }

    private fun resolveMimeType(ext: String, category: FormatCategory): String {
        return when (ext.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "opus", "ogg" -> "audio/ogg"
            "webm" -> if (category == FormatCategory.MP3) "audio/webm" else "video/webm"
            "mkv" -> "video/x-matroska"
            "mp4" -> "video/mp4"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> when (category) {
                FormatCategory.MP3 -> "audio/mpeg"
                FormatCategory.IMAGE -> "image/jpeg"
                FormatCategory.VIDEO -> "video/mp4"
            }
        }
    }
}
