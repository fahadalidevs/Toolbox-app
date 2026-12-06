package com.example.toolbox.data.engine.ffmpeg

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.FFmpegSessionCompleteCallback
import com.arthenica.ffmpegkit.LogCallback
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.StatisticsCallback
import com.example.toolbox.core.util.ProcessingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Pattern
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Thin, cancellable coroutine wrapper around FFmpeg-Kit.
 *
 * Progress comes from three sources, in order of reliability:
 *  1. the `-statistics` callback ffmpeg-kit emits while encoding,
 *  2. `time=hh:mm:ss.xx` status lines in the log stream,
 *  3. a conservative time based interpolation for operations that report nothing.
 */
@Singleton
class FfmpegEngine @Inject constructor() {

    /** Runs a single command. Throws [ProcessingException] on failure, [CancellationException] on cancel. */
    suspend fun run(
        command: FfmpegCommand,
        onProgress: (Float, String) -> Unit,
    ): Unit = coroutineScope {
        val startedAt = System.currentTimeMillis()
        val durationMs = command.durationMs
        val label = command.label
        val statsSeen = AtomicBoolean(false)
        val reportedPermille = AtomicLong(0)

        suspend fun report(mediaMs: Double) {
            if (durationMs <= 0) return
            val fraction = (mediaMs / durationMs).coerceIn(0.0, 0.995)
            val permille = (fraction * 1000).toLong()
            if (permille <= reportedPermille.get()) return
            reportedPermille.set(permille)
            onProgress(fraction.toFloat(), label)
        }

        // Fallback: nothing reported after 2 s -> interpolate so the UI still moves.
        val fallback: Job = launch {
            delay(2_000)
            if (statsSeen.get()) return@launch
            val expectedWallMs = (durationMs / 4.0).coerceIn(4_000.0, 300_000.0)
            while (true) {
                delay(700)
                val elapsed = (System.currentTimeMillis() - startedAt).toDouble()
                val fraction = (elapsed / expectedWallMs).coerceAtMost(0.95)
                val permille = (fraction * 1000).toLong()
                if (permille > reportedPermille.getAndSet(permille)) {
                    onProgress(fraction.toFloat(), label)
                }
            }
        }

        try {
            suspendCancellableCoroutine { continuation ->
                val complete = FFmpegSessionCompleteCallback { session ->
                    try {
                        val returnCode = session.returnCode
                        when {
                            returnCode == null ->
                                if (continuation.isActive) {
                                    continuation.resumeWithException(engineFailure(session, label))
                                }

                            ReturnCode.isCancel(returnCode) ->
                                if (continuation.isActive) {
                                    continuation.resumeWithException(CancellationException("Cancelled"))
                                }

                            ReturnCode.isSuccess(returnCode) ->
                                if (continuation.isActive) continuation.resume(Unit)

                            else ->
                                if (continuation.isActive) {
                                    continuation.resumeWithException(engineFailure(session, label))
                                }
                        }
                    } catch (alreadyResumed: IllegalStateException) {
                        // Cancellation raced the completion callback - ignore.
                    }
                }

                val logCallback = LogCallback { log ->
                    val message = log.message.orEmpty()
                    statusTimeMs(message)?.let { timeMs ->
                        statsSeen.set(true)
                        val fraction = if (durationMs > 0) timeMs / durationMs else 0.0
                        val permille = (fraction.coerceIn(0.0, 0.995) * 1000).toLong()
                        if (permille > reportedPermille.getAndSet(permille)) {
                            onProgress(fraction.toFloat(), label)
                        }
                    }
                }

                val statisticsCallback = StatisticsCallback { statistics ->
                    statsSeen.set(true)
                    val timeMs = statistics.time
                    val fraction = if (durationMs > 0) timeMs / durationMs else 0.0
                    val permille = (fraction.coerceIn(0.0, 0.995) * 1000).toLong()
                    if (permille > reportedPermille.getAndSet(permille)) {
                        onProgress(fraction.toFloat(), label)
                    }
                }

                val session = FFmpegKit.executeWithArgumentsAsync(
                    command.args.toTypedArray(),
                    complete,
                    logCallback,
                    statisticsCallback,
                )

                continuation.invokeOnCancellation {
                    runCatching { session.cancel() }
                    runCatching { FFmpegKit.cancel(session.sessionId) }
                }
            }
        } finally {
            fallback.cancel()
        }

        // Make sure the output really exists before we declare success.
        command.outputs.forEach { output ->
            if (!output.exists() || output.length() == 0L) {
                throw ProcessingException.EngineFailed("ffmpeg produced no output (${output.name})")
            }
        }
        onProgress(1f, label)
    }

    /** Runs several steps of one job, reporting a single 0..1 progress. */
    suspend fun runAll(
        commands: List<FfmpegCommand>,
        onProgress: (Float, String) -> Unit,
    ) {
        if (commands.isEmpty()) return
        commands.forEachIndexed { index, command ->
            run(command) { fraction, stage ->
                val overall = if (commands.size == 1) {
                    fraction
                } else {
                    ((index + fraction.coerceIn(0f, 1f)) / commands.size).coerceIn(0f, 1f)
                }
                onProgress(overall, stage)
            }
        }
        onProgress(1f, commands.last().label)
    }

    // ---------------------------------------------------------------------------- helpers

    private val statusPattern: Pattern = Pattern.compile("time=(\\d{1,2}):(\\d{2}):(\\d{2}(?:\\.\\d+)?)")

    private fun statusTimeMs(message: String): Double? {
        if (!message.contains("time=")) return null
        val matcher = statusPattern.matcher(message)
        if (!matcher.find()) return null
        val hours = matcher.group(1).toDoubleOrNull() ?: return null
        val minutes = matcher.group(2).toDoubleOrNull() ?: return null
        val seconds = matcher.group(3).toDoubleOrNull() ?: return null
        return ((hours * 3600) + (minutes * 60) + seconds) * 1000.0
    }

    private fun engineFailure(session: FFmpegSession, stage: String): Throwable {
        val logs = runCatching { session.logsAsString }.getOrNull().orEmpty()
        val tail = logs.takeLast(1_500)
        val stack = session.failStackTrace.orEmpty()

        return when {
            tail.contains("No space left on device", ignoreCase = true) ->
                ProcessingException.NotEnoughSpace(requiredBytes = 0, availableBytes = 0)

            tail.contains("Unknown encoder", ignoreCase = true) ||
                tail.contains("Unrecognized option", ignoreCase = true) ||
                tail.contains("No such filter", ignoreCase = true) ->
                ProcessingException.UnsupportedCodec(extractReason(tail) ?: "operation not supported")

            tail.contains("moov atom not found", ignoreCase = true) ||
                tail.contains("Invalid data found when processing input", ignoreCase = true) ||
                tail.contains("Error opening input", ignoreCase = true) ->
                ProcessingException.CorruptedInput("the selected video")

            tail.contains("Permission denied", ignoreCase = true) ||
                tail.contains("No such file or directory", ignoreCase = true) ->
                ProcessingException.InputUnavailable("the selected file")

            else -> ProcessingException.EngineFailed(
                extractReason(tail) ?: stack.substringAfterLast('\n').ifBlank { "ffmpeg failed" },
            )
        }
    }

    /** Pulls the most useful `...: reason` sentence out of an FFmpeg log tail. */
    private fun extractReason(logs: String): String? {
        val lines = logs.lineSequence()
            .filter { it.isNotBlank() && !it.startsWith("[") && !it.startsWith("ffmpeg version") }
            .toList()
        val candidate = lines.lastOrNull { it.contains(':') || it.contains("failed", ignoreCase = true) }
            ?: lines.lastOrNull()
        return candidate?.trim()?.take(160)?.takeIf { it.isNotBlank() }
    }

    companion object {
        /** Small helper for tests - extracts a `time=` value from a status line. */
        fun parseStatusLine(message: String): Double? {
            val matcher = Pattern.compile("time=(\\d{1,2}):(\\d{2}):(\\d{2}(?:\\.\\d+)?)")
                .matcher(message)
            if (!matcher.find()) return null
            val h = matcher.group(1).toDoubleOrNull() ?: return null
            val m = matcher.group(2).toDoubleOrNull() ?: return null
            val s = matcher.group(3).toDoubleOrNull() ?: return null
            return (h * 3600 + m * 60 + s) * 1000.0
        }
    }
}
