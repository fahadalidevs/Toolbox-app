package com.example.toolbox.data.engine

import android.content.Context
import android.net.Uri
import com.example.toolbox.core.util.ProcessingException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-job scratch directory.
 *
 * FFmpeg needs real file paths, so content:// URIs handed in by the photo picker are copied
 * here first (one bounded copy, deleted as soon as the job finishes).
 * Media3 reads `content://` directly and does not need the copies.
 */
@Singleton
class JobWorkspace @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun root(): File = File(context.cacheDir, "jobs").apply { mkdirs() }

    fun dirFor(jobId: String): File = File(root(), jobId).apply { mkdirs() }

    /**
     * Materializes one input. Files already living on disk (share-sheet file paths) are used
     * in place; content URIs are copied.
     */
    suspend fun materialize(
        dir: File,
        uri: Uri,
        displayName: String,
        index: Int = 0,
    ): File = withContext(Dispatchers.IO) {
        val scheme = uri.scheme
        if (scheme == null || scheme == "file") {
            val path = uri.path ?: throw ProcessingException.InputUnavailable(displayName)
            val file = File(path)
            if (!file.exists()) throw ProcessingException.InputUnavailable(displayName)
            return@withContext file
        }

        val extension = extensionOf(displayName, mimeOf(uri))
        val target = File(dir, "input_$index.$extension")
        if (target.exists() && target.length() > 0L) return@withContext target

        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { out -> input.copyTo(out) }
            } ?: throw ProcessingException.InputUnavailable(displayName)
        } catch (error: ProcessingException) {
            target.delete()
            throw error
        } catch (error: Exception) {
            target.delete()
            throw ProcessingException.InputUnavailable(displayName)
        }
        if (!target.exists() || target.length() == 0L) {
            throw ProcessingException.CorruptedInput(displayName)
        }
        target
    }

    fun outputFile(dir: File, name: String): File {
        val file = File(dir, name)
        if (file.exists()) file.delete()
        return file
    }

    fun cleanup(jobId: String) {
        runCatching { dirFor(jobId).deleteRecursively() }
    }

    fun bytesUsed(jobId: String): Long = runCatching {
        dirFor(jobId).walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

    private fun mimeOf(uri: Uri): String =
        runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "video/mp4"

    private fun extensionOf(displayName: String, mime: String): String {
        val fromName = displayName.substringAfterLast('.', "")
        if (fromName.length in 2..5 && fromName.all { it.isLetterOrDigit() }) {
            return fromName.lowercase()
        }
        return when {
            mime.startsWith("video/quicktime") -> "mov"
            mime.startsWith("video/webm") -> "webm"
            mime.endsWith("x-matroska") -> "mkv"
            mime.startsWith("image/gif") -> "gif"
            mime.startsWith("image/") -> "jpg"
            mime.startsWith("audio/") -> mime.substringAfterLast('/')
            else -> "mp4"
        }
    }
}
