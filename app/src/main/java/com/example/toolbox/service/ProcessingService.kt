package com.example.toolbox.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.toolbox.MainActivity
import com.example.toolbox.R
import com.example.toolbox.core.util.FormatUtils
import com.example.toolbox.core.util.ProcessingException
import com.example.toolbox.data.repository.DefaultJobRepository
import com.example.toolbox.data.storage.MediaCollection
import com.example.toolbox.data.storage.OutputPublisher
import com.example.toolbox.data.engine.JobWorkspace
import com.example.toolbox.domain.engine.VideoProcessor
import com.example.toolbox.domain.model.JobStatus
import com.example.toolbox.domain.model.OutputFile
import com.example.toolbox.domain.model.VideoJob
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Foreground service that owns the job queue.
 *
 * It keeps the process alive while a transcode runs, publishes results to MediaStore and
 * mirrors every state change into the progress notification (percentage, elapsed / remaining
 * time, cancel action).
 */
@AndroidEntryPoint
class ProcessingService : android.app.Service() {

    @Inject lateinit var repository: DefaultJobRepository
    @Inject lateinit var processor: VideoProcessor
    @Inject lateinit var publisher: OutputPublisher
    @Inject lateinit var workspace: JobWorkspace

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var driver: Job? = null
    private var currentRun: Job? = null
    private var currentJobId: String? = null
    private var cancelCollector: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        cancelCollector = scope.launch {
            repository.cancelRequests.collect { id ->
                if (id == currentJobId) currentRun?.cancel()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                val id = intent.getStringExtra(EXTRA_JOB_ID)
                if (id != null) {
                    repository.cancel(id)
                    if (id == currentJobId) currentRun?.cancel()
                }
            }

            ACTION_STOP -> {
                stopEverything()
                return START_NOT_STICKY
            }
        }

        val job = repository.pending.value.firstOrNull { it.status == JobStatus.QUEUED }
        startAsForeground(job)

        if (driver?.isActive != true) {
            driver = scope.launch { drainQueue() }
        }
        return START_NOT_STICKY
    }

    /** Runs queued jobs one after another until the queue is empty. */
    private suspend fun drainQueue() {
        while (kotlin.coroutines.coroutineContext.isActive) {
            val next = repository.pending.value.firstOrNull { it.status == JobStatus.QUEUED } ?: break
            runJob(next)
        }
        withContext(Dispatchers.Main.immediate) { stopEverything() }
    }

    private suspend fun runJob(job: VideoJob) {
        currentJobId = job.id
        repository.markRunning(job.id)
        updateNotification(repository.job(job.id) ?: job, 0, getString(R.string.notif_preparing))

        val run: Job = scope.launch {
            try {
                val cacheOutputs = processor.process(job) { fraction, stage ->
                    val updated = repository.job(job.id) ?: job
                    repository.updateProgress(job.id, fraction, stage)
                    updateNotification(updated.copy(progress = fraction, stage = stage), -1, stage)
                }

                val published = publish(job, cacheOutputs)
                repository.complete(job.id, published)
                repository.attachPublishedUri(job.id, published.first().uri)
                updateNotification(
                    repository.job(job.id) ?: job,
                    1,
                    getString(R.string.notif_done),
                    ongoing = false,
                )
            } catch (cancelled: CancellationException) {
                repository.cancel(job.id)
                throw cancelled
            } catch (error: Throwable) {
                val friendly = error as? ProcessingException
                    ?: ProcessingException.EngineFailed(error.message ?: "unknown error")
                repository.fail(job.id, friendly)
                updateNotification(
                    repository.job(job.id) ?: job,
                    -1,
                    friendly.message.orEmpty(),
                    ongoing = false,
                    isError = true,
                )
            } finally {
                currentRun = null
                currentJobId = null
                workspace.cleanup(job.id)
            }
        }
        currentRun = run
        run.join()
    }

    /** Copies cache files into Movies/Pictures/Music/Downloads and returns the new outputs. */
    private suspend fun publish(job: VideoJob, outputs: List<OutputFile>): List<OutputFile> =
        withContext(Dispatchers.IO) {
            outputs.mapIndexed { index, output ->
                val file = output.cachePath?.let { java.io.File(it) }
                if (file == null || !file.exists()) return@mapIndexed output
                val collection: MediaCollection = publisher.collectionFor(output.mimeType)
                val baseName = job.outputs.getOrNull(index)?.displayName
                    ?: output.displayName
                val name = publisher.nextAvailableName(collection, baseName)
                val uri = publisher.publish(file, collection, name, output.mimeType)
                output.copy(uri = uri, displayName = name)
            }
        }

    private fun stopEverything() {
        currentRun?.cancel()
        driver?.cancel()
        cancelCollector?.cancel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    override fun onDestroy() {
        currentRun?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    // --------------------------------------------------------------------- notification

    private fun startAsForeground(job: VideoJob?) {
        val notification = buildNotification(
            job,
            job?.progress ?: 0f,
            job?.stage ?: getString(R.string.notif_waiting),
        )
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(
        job: VideoJob,
        percentOverride: Int,
        stage: String,
        ongoing: Boolean = job.status.isRunningOrQueued,
        isError: Boolean = job.status == JobStatus.FAILED,
    ) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 33 && !manager.areNotificationsEnabled()) return
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(
                job = job,
                progress = if (percentOverride >= 0) percentOverride / 100f else job.progress,
                stage = stage,
                ongoing = ongoing,
                isError = isError,
            ),
        )
    }

    private fun buildNotification(
        job: VideoJob?,
        progress: Float,
        stage: String,
        ongoing: Boolean = true,
        isError: Boolean = false,
    ): android.app.Notification {
        val title = job?.toolTitle ?: getString(R.string.app_name)
        val elapsed = job?.elapsedMs ?: 0L
        val text = buildString {
            append(stage)
            if (job != null && progress in 0f..0.999f && job.status == JobStatus.RUNNING) {
                append("  ·  ")
                append(FormatUtils.formatPercent(progress))
                append("  ·  ")
                append(FormatUtils.formatElapsed(elapsed))
                job.remainingMs?.let {
                    append("  ·  ")
                    append(FormatUtils.formatRemaining(it))
                }
            } else if (job?.status == JobStatus.COMPLETED) {
                append("  ·  ")
                append(job.outputs.firstOrNull()?.let { FormatUtils.formatBytes(it.sizeBytes) } ?: "")
            }
        }

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_video)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setColor(ContextCompat.getColor(this, R.color.notification_accent))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(ongoing && !isError)

        if (job != null && job.status == JobStatus.RUNNING && progress in 0f..0.999f) {
            builder.setProgress(1000, (progress * 1000).toInt(), false)
        } else {
            builder.setProgress(0, 0, false)
        }

        if (job != null && job.status.isRunningOrQueued) {
            val cancelIntent = PendingIntent.getService(
                this,
                job.id.hashCode(),
                Intent(this, ProcessingService::class.java).apply {
                    action = ACTION_CANCEL
                    putExtra(EXTRA_JOB_ID, job.id)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, getString(R.string.notif_cancel), cancelIntent)
        }

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ProcessingService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        builder.addAction(0, getString(R.string.notif_dismiss), stopIntent)

        return builder.build()
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(CHANNEL_ID) == null
        ) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = getString(R.string.notif_channel_description)
                    setShowBadge(false)
                },
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "processing"
        const val NOTIFICATION_ID = 4711
        const val ACTION_CANCEL = "com.example.toolbox.action.CANCEL_JOB"
        const val ACTION_STOP = "com.example.toolbox.action.STOP"

        private const val EXTRA_JOB_ID = "job_id"

        fun start(context: Context) {
            val intent = Intent(context, ProcessingService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancelJob(context: Context, jobId: String) {
            val intent = Intent(context, ProcessingService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_JOB_ID, jobId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ProcessingService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }
    }
}
