package com.omnitrack.app.data.reader

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ReaderImageExporter {

    suspend fun saveSingleIllustration(
        context: Context,
        bookTitle: String,
        illustration: EpubIllustration
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val srcFile = File(illustration.filePath)
            require(srcFile.exists()) { "Illustration file not found" }
            val ext = srcFile.extension.lowercase().ifBlank { "jpg" }
            val mime = when (ext) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                "gif" -> "image/gif"
                else -> "image/jpeg"
            }
            val safeBookFolder = sanitizeFileName(bookTitle).ifBlank { "OmniTrack_Book" }
            val seq = (illustration.index + 1).toString().padStart(3, '0')
            val safeChapter = sanitizeFileName(illustration.chapterTitle).take(32).ifBlank { "Illustration" }
            val displayName = "${seq}_${safeChapter}.$ext"
            writeImageToGallery(context, srcFile, safeBookFolder, displayName, mime)
            displayName
        }
    }

    suspend fun saveAllIllustrations(
        context: Context,
        bookTitle: String,
        illustrations: List<EpubIllustration>,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var saved = 0
            val total = illustrations.size
            illustrations.forEachIndexed { idx, illus ->
                val res = saveSingleIllustration(context, bookTitle, illus)
                if (res.isSuccess) saved++
                onProgress(idx + 1, total)
            }
            saved
        }
    }

    private fun writeImageToGallery(
        context: Context,
        srcFile: File,
        subFolder: String,
        displayName: String,
        mimeType: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/OmniTrack/$subFolder"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create MediaStore entry")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(srcFile).use { inp -> inp.copyTo(out) }
            } ?: throw IllegalStateException("Could not open MediaStore output stream")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "OmniTrack/$subFolder"
            ).apply { mkdirs() }
            val dest = File(dir, displayName)
            FileInputStream(srcFile).use { inp ->
                FileOutputStream(dest).use { out -> inp.copyTo(out) }
            }
        }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("""[^a-zA-Z0-9._\- ]+"""), "_")
            .trim()
            .replace(Regex("""\s+"""), "_")
            .take(48)
    }
}
