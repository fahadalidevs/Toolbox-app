package com.example.toolbox.ui.batch

import androidx.lifecycle.ViewModel
import com.example.toolbox.domain.model.VideoJob
import com.example.toolbox.domain.repository.JobRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * State + user actions for the processing queue screen (MVVM / UDF).
 *
 * The screen itself is read only: every mutation goes through [JobRepository] so the
 * foreground service, the progress notification and the UI always observe the same queue.
 */
@HiltViewModel
class BatchQueueViewModel @Inject constructor(
    private val repository: JobRepository,
) : ViewModel() {

    /** Live queue, newest first. */
    val jobs: StateFlow<List<VideoJob>> = repository.jobs

    /** Re-queues a failed or cancelled job. No-op while the job is running. */
    fun retry(id: String) {
        repository.retry(id)
    }

    /** Drops a single entry from the history. */
    fun remove(id: String) {
        repository.remove(id)
    }

    /** Removes every finished entry (completed / failed / cancelled). */
    fun clearFinished() {
        repository.clearFinished()
    }

    /**
     * Marks the job as cancelled. The running [com.example.toolbox.service.ProcessingService]
     * observes `cancelRequests` and aborts the native FFmpeg / Media3 session.
     */
    fun cancel(id: String) {
        repository.cancel(id)
    }
}
