package com.webapp.shell

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

object FileSaver {
    private val illegal = Regex("[\\\\/:*?\"<>|]")

    fun save(context: Context, source: File, fileName: String, mimeType: String): String {
        val name = fileName.replace(illegal, "_").ifBlank { "file_${System.currentTimeMillis()}" }
        val mime = mimeType.substringBefore(";").ifBlank { "application/octet-stream" }
        val app = context.applicationInfo.loadLabel(context.packageManager).toString().replace(illegal, "_")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val (folder, collection) = when {
                mime.startsWith("image/") -> Environment.DIRECTORY_PICTURES to MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                mime.startsWith("video/") -> Environment.DIRECTORY_MOVIES to MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                mime.startsWith("audio/") -> Environment.DIRECTORY_MUSIC to MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                else -> Environment.DIRECTORY_DOWNLOADS to MediaStore.Downloads.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/$app")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values) ?: throw IOException("Cannot create file")
            val output = resolver.openOutputStream(uri) ?: throw IOException("Cannot open file")
            output.use { out -> source.inputStream().use { it.copyTo(out) } }
            return "$folder/$app/$name"
        }

        val target = try {
            @Suppress("DEPRECATION")
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            source.copyTo(File(File(downloads, app), name), overwrite = true)
        } catch (_: Exception) {
            source.copyTo(File(context.getExternalFilesDir(null), name), overwrite = true)
        }
        MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf(mime), null)
        return target.path
    }
}
