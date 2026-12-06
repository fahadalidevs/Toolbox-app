package com.example.toolbox.domain.model

import android.net.Uri

/** Result of probing a media file without decoding it (MediaMetadataRetriever + MediaExtractor). */
data class VideoInfo(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    /** Rotation stored in the container metadata (0 / 90 / 180 / 270). */
    val rotationDegrees: Int = 0,
    /** Frames per second, 0 when unknown. */
    val frameRate: Float = 0f,
    /** Total bitrate in bits per second, 0 when unknown. */
    val bitrateBps: Long = 0,
    val videoMime: String? = null,
    val audioMime: String? = null,
    val hasAudio: Boolean = true,
    val mimeType: String = "video/*",
) {
    /** Width/height after applying the container rotation (what the user actually sees). */
    val displayWidth: Int get() = if (rotationDegrees % 180 == 0) width else height
    val displayHeight: Int get() = if (rotationDegrees % 180 == 0) height else width

    val displaySize: String get() = "${displayWidth}×$displayHeight"

    val averageVideoBitrateKbps: Long
        get() = if (durationMs > 0 && bitrateBps > 0) bitrateBps / 1000 else 0

    companion object {
        val Unknown = VideoInfo(
            uri = Uri.EMPTY,
            displayName = "Unknown",
            sizeBytes = 0,
            durationMs = 0,
            width = 0,
            height = 0,
        )
    }
}
