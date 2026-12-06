package com.example.toolbox.data.storage

import android.content.ContentResolver
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.example.toolbox.core.util.ProcessingException
import com.example.toolbox.domain.engine.MediaAnalyzer
import com.example.toolbox.domain.model.JobInput
import com.example.toolbox.domain.model.VideoInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Metadata of a file the user picked, without decoding a single frame. */
data class PickedFile(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
)

/** Reads `ContentResolver` metadata for picker / share-sheet URIs. */
@Singleton
class InputResolver @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun resolve(uri: Uri, fallbackMimeType: String? = null): PickedFile {
        val resolver: ContentResolver = context.contentResolver
        val mime = resolver.getType(uri) ?: fallbackMimeType ?: "video/*"
        var name = uri.lastPathSegment ?: "video"
        var size = 0L

        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    name = cursor.getString(nameIndex) ?: name
                }
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
        if (size <= 0L) size = queryFileSize(uri)
        return PickedFile(uri, name, size, mime)
    }

    fun toJobInput(uri: Uri, fallbackMimeType: String? = null): JobInput {
        val file = resolve(uri, fallbackMimeType)
        return JobInput(
            uri = file.uri,
            displayName = file.displayName,
            sizeBytes = file.sizeBytes,
            mimeType = file.mimeType,
        )
    }

    fun toJobInputs(uris: List<Uri>, fallbackMimeType: String? = null): List<JobInput> =
        uris.map { toJobInput(it, fallbackMimeType) }

    private fun queryFileSize(uri: Uri): Long = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
    }.getOrNull() ?: 0L
}

/** Probes media files using the platform APIs only - no decoding, no FFmpeg needed. */
@Singleton
class MediaProbe @Inject constructor(
    @ApplicationContext private val context: Context,
    private val inputResolver: InputResolver,
) : MediaAnalyzer {

    override suspend fun probe(uri: Uri, fallbackName: String): VideoInfo =
        withContext(Dispatchers.IO) {
            val picked = inputResolver.resolve(uri)
            val name = picked.displayName.ifBlank { fallbackName }
            if (picked.mimeType.startsWith("image/")) {
                return@withContext VideoInfo(
                    uri = uri,
                    displayName = name,
                    sizeBytes = picked.sizeBytes,
                    durationMs = 0,
                    width = 0,
                    height = 0,
                    mimeType = picked.mimeType,
                )
            }

            val retriever = MediaMetadataRetriever()
            var duration = 0L
            var width = 0
            var height = 0
            var rotation = 0
            var fps = 0f
            var bitrate = 0L
            var hasAudio = false
            try {
                retriever.setDataSource(context, uri)
                duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
                bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toLongOrNull() ?: 0L
                hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                    ?.equals("yes", ignoreCase = true) == true
                fps = runCatching {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                        ?.toFloatOrNull()
                }.getOrNull() ?: 0f
            } catch (error: Exception) {
                throw ProcessingException.CorruptedInput(name)
            } finally {
                runCatching { retriever.release() }
            }

            var videoMime: String? = null
            var audioMime: String? = null
            runCatching {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    for (index in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(index)
                        val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                        when {
                            mime.startsWith("video/") && videoMime == null -> videoMime = mime
                            mime.startsWith("audio/") && audioMime == null -> audioMime = mime
                        }
                        if (width == 0 && format.containsKey(MediaFormat.KEY_WIDTH)) {
                            width = format.getInteger(MediaFormat.KEY_WIDTH)
                            height = format.getInteger(MediaFormat.KEY_HEIGHT)
                        }
                        if (bitrate == 0L && format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            bitrate = format.getInteger(MediaFormat.KEY_BIT_RATE).toLong()
                        }
                        if (fps == 0f && format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            fps = runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }
                                .getOrElse {
                                    runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                                        .getOrDefault(0f)
                                }
                        }
                    }
                } finally {
                    runCatching { extractor.release() }
                }
            }

            if (duration <= 0L && videoMime != null) {
                throw ProcessingException.CorruptedInput(name)
            }

            VideoInfo(
                uri = uri,
                displayName = name,
                sizeBytes = picked.sizeBytes,
                durationMs = duration,
                width = width,
                height = height,
                rotationDegrees = rotation,
                frameRate = fps,
                bitrateBps = bitrate,
                videoMime = videoMime,
                audioMime = audioMime,
                hasAudio = audioMime != null || hasAudio,
                mimeType = picked.mimeType,
            )
        }
}
