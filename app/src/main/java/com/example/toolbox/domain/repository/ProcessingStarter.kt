package com.example.toolbox.domain.repository

/**
 * Thin bridge between the (framework free) repository and Android.
 *
 * The repository asks the app to keep the foreground service alive whenever a job is queued;
 * the app layer implements this with `ContextCompat.startForegroundService`.
 */
interface ProcessingStarter {
    /** Starts (or keeps) the foreground processing service when there is work to do. */
    fun ensureStarted()

    /** Asks the service to stop once the queue is empty (it also stops itself). */
    fun stopIfIdle()
}
