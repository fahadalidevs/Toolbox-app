package com.example.toolbox.core.util

/**
 * User facing failures. Every [ProcessingException] carries a message that can be shown
 * verbatim in the UI or in the progress notification, so users never see a raw stack trace.
 */
sealed class ProcessingException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    /** The device (or the bundled FFmpeg build) cannot decode/encode this stream. */
    class UnsupportedCodec(detail: String) : ProcessingException(
        "This video uses a codec that can't be processed here ($detail). " +
            "Try converting it to MP4 (H.264) first.",
    )

    /** Not enough free space on the device for the requested output. */
    class NotEnoughSpace(requiredBytes: Long, availableBytes: Long) : ProcessingException(
        "Not enough storage space: this export needs about " +
            "${FormatUtils.formatBytes(requiredBytes)} but only " +
            "${FormatUtils.formatBytes(availableBytes)} is free.",
    )

    /** Truncated / damaged media file. */
    class CorruptedInput(fileName: String) : ProcessingException(
        "\"$fileName\" looks damaged or incomplete and could not be read.",
    )

    /** The user revoked the picker permission or the file disappeared. */
    class InputUnavailable(fileName: String) : ProcessingException(
        "The file \"$fileName\" is no longer available. Pick it again and retry.",
    )

    /** The user pressed cancel. */
    class Cancelled : ProcessingException("Processing was cancelled.")

    /** Storage write failure (MediaStore). */
    class SaveFailed(detail: String) : ProcessingException(
        "The result could not be saved to your gallery: $detail",
    )

    /** FFmpeg / Media3 returned a non zero exit code. */
    class EngineFailed(detail: String) : ProcessingException(
        "Processing failed: $detail",
    )

    companion object {
        /** Maps any throwable to a message safe to show to the user. */
        fun userMessageOf(error: Throwable): String = when (error) {
            is ProcessingException -> error.message.orEmpty()
            else -> error.message?.takeIf { it.isNotBlank() }
                ?: "Something went wrong while processing this video. Please try again."
        }
    }
}
