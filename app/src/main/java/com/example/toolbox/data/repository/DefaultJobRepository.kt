package com.example.toolbox.data.repository

import com.example.toolbox.domain.model.JobInput
import com.example.toolbox.domain.model.JobStatus
import com.example.toolbox.domain.model.OutputFile
import com.example.toolbox.domain.model.ProcessingSpec
import com.example.toolbox.domain.model.VideoJob
import com.example.toolbox.domain.repository.JobRepository
import com.example.toolbox.domain.repository.ProcessingStarter
import com.example.toolbox.core.util.ProcessingException
import com.example.toolbox.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * In-memory queue of every job. A singleton so the UI, the foreground service and the
 * notification all observe exactly the same state (unidirectional data flow).
 */
@Singleton
class DefaultJobRepository @Inject constructor(
    @ApplicationScope private val scope: CoroutineScope,
    private val processingStarter: ProcessingStarter,
) : JobRepository {

    private val _jobs = MutableStateFlow<List<VideoJob>>(emptyList())
    private val _cancelRequests = MutableSharedFlow<String>(extraBufferCapacity = 16)

    override val jobs: StateFlow<List<VideoJob>> = _jobs.asStateFlow()

    override val cancelRequests: SharedFlow<String> = _cancelRequests.asSharedFlow()

    override val pending: StateFlow<List<VideoJob>> = jobs
        .map { list -> list.filter { it.status.isRunningOrQueued } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun job(id: String): VideoJob? = _jobs.value.firstOrNull { it.id == id }

    override fun observe(id: String): kotlinx.coroutines.flow.Flow<VideoJob> =
        jobs.map { list -> list.first { it.id == id } }

    override fun enqueue(
        toolId: String,
        toolTitle: String,
        spec: ProcessingSpec,
        inputs: List<JobInput>,
        batchIndex: Int,
        batchSize: Int,
    ): VideoJob {
        val job = VideoJob(
            id = VideoJob.newId(),
            toolId = toolId,
            toolTitle = toolTitle,
            spec = spec,
            inputs = inputs,
            batchIndex = batchIndex,
            batchSize = batchSize,
        )
        _jobs.update { listOf(job) + it }
        processingStarter.ensureStarted()
        return job
    }

    override fun enqueueBatch(
        toolId: String,
        toolTitle: String,
        spec: ProcessingSpec,
        inputs: List<JobInput>,
    ): List<VideoJob> {
        val created = inputs.mapIndexed { index, input ->
            VideoJob(
                id = VideoJob.newId(),
                toolId = toolId,
                toolTitle = toolTitle,
                spec = spec,
                inputs = listOf(input),
                batchIndex = index,
                batchSize = inputs.size,
            )
        }
        _jobs.update { created + it }
        processingStarter.ensureStarted()
        return created
    }

    // ------------------------------------------------------------------ worker side mutations

    override fun markRunning(id: String) = mutate(id) {
        it.copy(
            status = JobStatus.RUNNING,
            startedAt = it.startedAt ?: System.currentTimeMillis(),
            finishedAt = null,
            stage = "Preparing",
            progress = 0f,
        )
    }

    override fun updateProgress(id: String, fraction: Float, stage: String) = mutate(id) {
        if (it.status != JobStatus.RUNNING) it
        else it.copy(progress = fraction.coerceIn(0f, 1f), stage = stage)
    }

    override fun complete(id: String, outputs: List<OutputFile>) {
        mutate(id) {
            it.copy(
                status = JobStatus.COMPLETED,
                progress = 1f,
                stage = "Done",
                outputs = outputs,
                finishedAt = System.currentTimeMillis(),
                error = null,
            )
        }
        stopServiceWhenIdle()
    }

    override fun fail(id: String, error: ProcessingException) {
        mutate(id) {
            it.copy(
                status = JobStatus.FAILED,
                stage = "Failed",
                error = error,
                finishedAt = System.currentTimeMillis(),
            )
        }
        stopServiceWhenIdle()
    }

    override fun cancel(id: String) {
        mutate(id) { job ->
            if (job.status.isFinished) job
            else job.copy(
                status = JobStatus.CANCELLED,
                stage = "Cancelled",
                finishedAt = System.currentTimeMillis(),
            )
        }
        _cancelRequests.tryEmit(id)
        stopServiceWhenIdle()
    }

    // ------------------------------------------------------------------- UI side mutations

    override fun retry(id: String): VideoJob? {
        val existing = job(id) ?: return null
        if (existing.status == JobStatus.RUNNING) return existing
        val requeued = existing.copy(
            status = JobStatus.QUEUED,
            progress = 0f,
            stage = "",
            startedAt = null,
            finishedAt = null,
            outputs = emptyList(),
            error = null,
            publishedUri = null,
        )
        _jobs.update { list -> list.map { if (it.id == id) requeued else it } }
        processingStarter.ensureStarted()
        return requeued
    }

    override fun clearFinished() {
        _jobs.update { list -> list.filter { !it.status.isFinished } }
    }

    override fun remove(id: String) {
        _jobs.update { list -> list.filterNot { it.id == id } }
        stopServiceWhenIdle()
    }

    override fun hasActiveJobs(): Boolean = _jobs.value.any { it.status.isRunningOrQueued }

    override fun activeJobIds(): List<String> =
        _jobs.value.filter { it.status.isRunningOrQueued }.map { it.id }

    override fun statusOf(id: String): JobStatus? = job(id)?.status

    /** Lets the service re-attach its published URI to the job record. */
    fun attachPublishedUri(id: String, uri: android.net.Uri) = mutate(id) {
        it.copy(publishedUri = uri)
    }

    private fun stopServiceWhenIdle() {
        if (!hasActiveJobs()) processingStarter.stopIfIdle()
    }

    private inline fun mutate(id: String, transform: (VideoJob) -> VideoJob) {
        _jobs.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }
}
