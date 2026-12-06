package com.example.toolbox.domain.model

import android.net.Uri
import com.example.toolbox.core.util.FormatUtils
import com.example.toolbox.core.util.ProcessingException

enum class JobStatus(val label: String) {
    QUEUED("Queued"),
    RUNNING("Processing"),
    COMPLETED("Done"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
    ;

    val isFinished: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELLED
    val isRunningOrQueued: Boolean get() = this == RUNNING || this == QUEUED
}

/** One file handed to the app: a video, a photo or a subtitle file. */
data class JobInput(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long = 0L,
    val mimeType: String = "video/*",
    val durationMs: Long = 0L,
) {
    val isVideo: Boolean get() = mimeType.startsWith("video")
    val isImage: Boolean get() = mimeType.startsWith("image")
}

/** A file produced by a job. A split job returns several, most tools return one. */
data class OutputFile(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    /** Absolute path inside the app cache, used for in-app preview. Null once cleaned up. */
    val cachePath: String? = null,
)

/**
 * A single unit of work. One job == one queue entry == one progress notification.
 *
 * The queue lives in memory (see [com.example.toolbox.domain.repository.JobRepository]);
 * finished results are persisted by Android through MediaStore so they survive process death.
 */
data class VideoJob(
    val id: String,
    val toolId: String,
    val toolTitle: String,
    val spec: ProcessingSpec,
    /** First entry is the primary input. */
    val inputs: List<JobInput>,
    val status: JobStatus = JobStatus.QUEUED,
    /** 0f..1f */
    val progress: Float = 0f,
    /** Human readable current step, e.g. "Encoding video". */
    val stage: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    /** Output preview, present as soon as the engine wrote the file. */
    val outputs: List<OutputFile> = emptyList(),
    val error: ProcessingException? = null,
    /** Index/size of the group this job belongs to (batch processing). */
    val batchIndex: Int = 0,
    val batchSize: Int = 1,
    /** Where the finished file is published (Movies/Video Toolkit, ...). */
    val publishedUri: Uri? = null,
) {
    val input: JobInput get() = inputs.first()

    val elapsedMs: Long
        get() {
            val start = startedAt ?: return 0
            val end = finishedAt ?: System.currentTimeMillis()
            return (end - start).coerceAtLeast(0)
        }

    /** Null until enough progress has been observed to say something useful. */
    val remainingMs: Long?
        get() {
            if (status != JobStatus.RUNNING || progress <= 0.05f) return null
            val elapsed = elapsedMs
            if (elapsed <= 0) return null
            val total = elapsed / progress
            return (total - elapsed).toLong().coerceAtLeast(0)
        }

    val progressLabel: String get() = FormatUtils.formatPercent(progress)

    /** Short one-liner for the queue list. */
    val summary: String
        get() = when (status) {
            JobStatus.RUNNING -> stage.ifBlank { "Processing" }
            JobStatus.QUEUED -> "Waiting"
            JobStatus.COMPLETED -> outputs.firstOrNull()?.let { FormatUtils.formatBytes(it.sizeBytes) }
                ?: "Done"
            JobStatus.FAILED -> error?.message ?: "Failed"
            JobStatus.CANCELLED -> "Cancelled"
        }

    val errorMessage: String? get() = error?.message

    companion object {
        fun newId(): String = "job-" + System.currentTimeMillis() + "-" +
            (0..9999).random()
    }
}
