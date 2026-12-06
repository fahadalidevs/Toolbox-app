package com.example.toolbox.domain.repository

import com.example.toolbox.domain.model.JobStatus
import com.example.toolbox.domain.model.ProcessingSpec
import com.example.toolbox.domain.model.VideoJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * In-memory queue + history of every job the user started. Implemented by
 * `data.repository.DefaultJobRepository` and exposed to the UI as a [StateFlow] so screens
 * recompose from a single stream (MVVM / UDF).
 *
 * The repository only owns *state*; execution lives in
 * `service.ProcessingService` which observes [jobs].
 */
interface JobRepository {

    /** Newest first. */
    val jobs: StateFlow<List<VideoJob>>

    /**
     * Emits the id of a job the user cancelled while it was running, so the worker can abort
     * the native FFmpeg session / Media3 transformer.
     */
    val cancelRequests: SharedFlow<String>

    /** Jobs that still have to run or are running right now. */
    val pending: StateFlow<List<VideoJob>>

    fun job(id: String): VideoJob?

    fun observe(id: String): Flow<VideoJob>

    /** Creates a queued job. Does not start processing - call [ProcessingStarter.ensureStarted]. */
    fun enqueue(
        toolId: String,
        toolTitle: String,
        spec: ProcessingSpec,
        inputs: List<com.example.toolbox.domain.model.JobInput>,
        batchIndex: Int = 0,
        batchSize: Int = 1,
    ): VideoJob

    /** Creates one queued job per input, all sharing the same settings. */
    fun enqueueBatch(
        toolId: String,
        toolTitle: String,
        spec: ProcessingSpec,
        inputs: List<com.example.toolbox.domain.model.JobInput>,
    ): List<VideoJob>

    // --- mutations performed by the worker/service ---
    fun markRunning(id: String)
    fun updateProgress(id: String, fraction: Float, stage: String)
    fun complete(id: String, outputs: List<com.example.toolbox.domain.model.OutputFile>)
    fun fail(id: String, error: com.example.toolbox.core.util.ProcessingException)
    fun cancel(id: String)

    // --- mutations performed by the UI ---
    /** Re-queues a failed/cancelled job. Returns the new job or null when nothing changed. */
    fun retry(id: String): VideoJob?
    fun clearFinished()
    fun remove(id: String)

    /** True while at least one job is queued or running. */
    fun hasActiveJobs(): Boolean

    fun activeJobIds(): List<String>

    fun statusOf(id: String): JobStatus?
}
