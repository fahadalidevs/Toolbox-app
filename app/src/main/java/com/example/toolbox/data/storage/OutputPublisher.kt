package com.example.toolbox.data.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.os.StatFs
import com.example.toolbox.core.util.ProcessingException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class MediaCollection(val folder: String) {
    MOVIES(Environment.DIRECTORY_MOVIES),
    PICTURES(Environment.DIRECTORY_PICTURES),
    MUSIC(Environment.DIRECTORY_MUSIC),
    DOWNLOADS(Environment.DIRECTORY_DOWNLOADS),
}

/**
 * Copies finished files out of the app sandbox into the public MediaStore, so they show up in
 * the gallery / music player and can be shared through a plain `content://` Uri.
 */
@Singleton
class OutputPublisher @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** Picks the right public folder for a mime type. */
    fun collectionFor(mimeType: String): MediaCollection = when {
        mimeType.startsWith("audio/") -> MediaCollection.MUSIC
        mimeType.startsWith("image/") -> MediaCollection.PICTURES
        mimeType.startsWith("video/") -> MediaCollection.MOVIES
        else -> MediaCollection.DOWNLOADS
    }

    /** Folder name used inside the collection. */
    private fun appFolder(collection: MediaCollection): String = when (collection) {
        MediaCollection.MOVIES -> "Video Toolkit"
        MediaCollection.PICTURES -> "Video Toolkit"
        MediaCollection.MUSIC -> "Video Toolkit"
        MediaCollection.DOWNLOADS -> "Video Toolkit"
    }

    /**
     * Publishes [source] (an app-cache file) and returns its content Uri.
     * The cache file is left alone; the caller decides when to delete it (it is still needed
     * for the before/after preview).
     */
    suspend fun publish(
        source: File,
        collection: MediaCollection,
        displayName: String,
        mimeType: String,
    ): Uri = withContext(Dispatchers.IO) {
        if (!source.exists()) {
            throw ProcessingException.SaveFailed("temporary file disappeared")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishScoped(source, collection, displayName, mimeType)
        } else {
            publishLegacy(source, collection, displayName, mimeType)
        }
    }

    private fun publishScoped(
        source: File,
        collection: MediaCollection,
        displayName: String,
        mimeType: String,
    ): Uri {
        val resolver = context.contentResolver
        val volume = if (collection == MediaCollection.DOWNLOADS && Build.VERSION.SDK_INT >= 29) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            primaryVolume(collection)
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                "${collection.folder}/${appFolder(collection)}",
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = resolver.insert(volume, values)
            ?: throw ProcessingException.SaveFailed("MediaStore rejected the file")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            } ?: throw ProcessingException.SaveFailed("could not open the destination stream")

            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw ProcessingException.SaveFailed(error.message ?: "write error")
        }
    }

    @Suppress("DEPRECATION")
    private fun publishLegacy(
        source: File,
        collection: MediaCollection,
        displayName: String,
        mimeType: String,
    ): Uri {
        val directory = Environment.getExternalStoragePublicDirectory(collection.folder)
        val folder = File(directory, appFolder(collection))
        if (!folder.exists() && !folder.mkdirs()) {
            throw ProcessingException.SaveFailed("cannot create ${folder.absolutePath}")
        }
        val target = File(folder, displayName)
        source.copyTo(target, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mimeType), null)
        return Uri.fromFile(target)
    }

    private fun primaryVolume(collection: MediaCollection): Uri = when (collection) {
        MediaCollection.PICTURES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        MediaCollection.MUSIC -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        MediaCollection.MOVIES -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        MediaCollection.DOWNLOADS -> MediaStore.Files.getContentUri("external")
    }

    /** Bytes free where the user's media lives - used to pre-flight big exports. */
    fun availableBytes(): Long = runCatching {
        val path = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Environment.getDataDirectory()
        } else {
            Environment.getExternalStorageDirectory()
        }
        StatFs(path.path).availableBlocksLong * StatFs(path.path).blockSizeLong
    }.getOrDefault(0L)

    /** Stable, collision free file name such as `clip_20261203_104501.mp4`. */
    fun uniqueName(baseName: String, extension: String): String {
        val cleaned = baseName.substringBeforeLast('.', baseName)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "video" }
            .take(60)
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
            .format(java.util.Date())
        return "${cleaned}_$stamp.$extension"
    }

    /** Makes sure a name does not collide with an existing MediaStore row. */
    fun nextAvailableName(collection: MediaCollection, name: String): String {
        val uri = primaryVolume(collection)
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var candidate = name
        var counter = 1
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        while (nameExists(uri, projection, candidate)) {
            counter++
            candidate = if (ext.isEmpty()) "${base}_$counter" else "${base}_$counter.$ext"
            if (counter > 99) return "${base}_${System.currentTimeMillis()}.$ext"
        }
        return candidate
    }

    private fun nameExists(uri: Uri, projection: Array<String>, name: String): Boolean =
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                "${MediaStore.MediaColumns.DISPLAY_NAME}=?",
                arrayOf(name),
                null,
            )?.use { it.count > 0 } ?: false
        }.getOrDefault(false)

    fun uriOfId(collection: MediaCollection, id: Long): Uri {
        val volume = when (collection) {
            MediaCollection.PICTURES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            MediaCollection.MUSIC -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            MediaCollection.MOVIES -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            MediaCollection.DOWNLOADS -> MediaStore.Files.getContentUri("external")
        }
        return ContentUris.withAppendedId(volume, id)
    }
}
