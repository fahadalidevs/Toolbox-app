package com.example.toolbox.data.engine

import android.graphics.BitmapFactory
import android.net.Uri
import com.example.toolbox.core.util.ProcessingException
import com.example.toolbox.data.engine.ffmpeg.FFmpegCommands
import com.example.toolbox.data.engine.ffmpeg.FfmpegEngine
import com.example.toolbox.data.storage.MediaProbe
import com.example.toolbox.data.storage.OutputPublisher
import com.example.toolbox.domain.engine.VideoProcessor
import com.example.toolbox.domain.model.AudioMode
import com.example.toolbox.domain.model.AudioCodec
import com.example.toolbox.domain.model.Container
import com.example.toolbox.domain.model.JobInput
import com.example.toolbox.domain.model.OutputFile
import com.example.toolbox.domain.model.ProcessingSpec
import com.example.toolbox.domain.model.SubtitleMode
import com.example.toolbox.domain.model.VideoCodec
import com.example.toolbox.domain.model.VideoInfo
import com.example.toolbox.domain.model.VideoJob
import com.example.toolbox.domain.usecase.OutputEstimator
import com.example.toolbox.domain.usecase.SourceStats
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Picks the fastest correct engine for each operation and turns a [VideoJob] into files.
 *
 * Routing rules (see the class docs of both engines for the rationale):
 *  - **Media3 / MediaCodec** for trim, crop-rotate-flip, merge, mute, speed and "plain"
 *    MP4/MOV conversions - hardware accelerated, so a 1080p trim finishes in seconds.
 *  - **Bundled FFmpeg** for everything the platform encoder cannot express: reverse, split,
 *    GIF, remux, compression, frame rate, colour, audio extraction, watermarks, blur,
 *    subtitles and slideshows.
 *
 * The returned files live in the job's cache directory; the foreground service publishes
 * them to MediaStore afterwards.
 */
@Singleton
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class RoutingVideoProcessor @Inject constructor(
    private val workspace: JobWorkspace,
    private val media3: Media3Engine,
    private val ffmpeg: FfmpegEngine,
    private val overlayRenderer: OverlayRenderer,
    private val slideshowPreparer: SlideshowPreparer,
    private val probe: MediaProbe,
    private val publisher: OutputPublisher,
) : VideoProcessor {

    override suspend fun process(
        job: VideoJob,
        onProgress: (fraction: Float, stage: String) -> Unit,
    ): List<OutputFile> {
        val spec = job.spec
        val dir = workspace.dirFor(job.id)
        val info = probeInput(job)
        val stats = toStats(info)

        preflight(spec, stats)
        onProgress(0f, "Preparing")

        val files = execute(job, spec, dir, info, stats, onProgress)
        if (files.isEmpty()) {
            throw ProcessingException.EngineFailed("the tool produced no output")
        }
        files.forEach { file ->
            if (!file.exists() || file.length() == 0L) {
                throw ProcessingException.EngineFailed("output file \"${file.name}\" is empty")
            }
        }
        onProgress(1f, "Done")
        return files.map { file -> toOutputFile(job, spec, file) }
    }

    // ------------------------------------------------------------------------ execution

    private suspend fun execute(
        job: VideoJob,
        spec: ProcessingSpec,
        dir: File,
        info: VideoInfo,
        stats: SourceStats,
        onProgress: (Float, String) -> Unit,
    ): List<File> = when (spec) {

        // ------------------------------------------------------------- Media3 pipelines

        is ProcessingSpec.Trim -> {
            val out = outputFile(dir, job, Container.MP4.extension)
            media3.export(
                Media3Engine.Request(
                    inputs = listOf(job.input.uri),
                    outputPath = out.path,
                    stage = spec.operationLabel,
                    clipStartMs = spec.startMs,
                    clipEndMs = spec.endMs,
                    enableTrimOptimization = true,
                ),
                onProgress,
            )
            listOf(out)
        }

        is ProcessingSpec.Crop -> {
            val out = outputFile(dir, job, Container.MP4.extension)
            media3.export(
                Media3Engine.Request(
                    inputs = listOf(job.input.uri),
                    outputPath = out.path,
                    stage = spec.operationLabel,
                    effects = media3.effectsFor(spec),
                ),
                onProgress,
            )
            listOf(out)
        }

        is ProcessingSpec.Merge -> {
            val out = outputFile(dir, job, Container.MP4.extension)
            media3.export(
                Media3Engine.Request(
                    inputs = job.inputs.map { it.uri },
                    outputPath = out.path,
                    stage = spec.operationLabel,
                ),
                onProgress,
            )
            listOf(out)
        }

        is ProcessingSpec.Speed -> if (!spec.reverse) {
            val out = outputFile(dir, job, Container.MP4.extension)
            media3.export(
                Media3Engine.Request(
                    inputs = listOf(job.input.uri),
                    outputPath = out.path,
                    stage = spec.operationLabel,
                    speed = spec.speed.coerceIn(0.25f, 4f),
                ),
                onProgress,
            )
            listOf(out)
        } else {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, Container.MP4.extension)
            val commands = if (spec.speed == 1f) {
                FFmpegCommands.reverseChunks(
                    input = input,
                    workDir = File(dir, "reverse"),
                    durationMs = info.durationMs,
                    hasAudio = info.hasAudio,
                    finalOutput = out,
                )
            } else {
                listOf(
                    FFmpegCommands.speed(input, out, spec, info.durationMs, info.hasAudio),
                )
            }
            ffmpeg.runAll(commands, onProgress)
            listOf(out)
        }

        // ---------------------------------------------------------- FFmpeg pipelines

        is ProcessingSpec.Convert -> if (canUseMedia3(spec)) {
            val out = outputFile(dir, job, spec.container.extension)
            media3.export(
                Media3Engine.Request(
                    inputs = listOf(job.input.uri),
                    outputPath = out.path,
                    stage = spec.operationLabel,
                    removeAudio = spec.removeAudio,
                ),
                onProgress,
            )
            listOf(out)
        } else {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, spec.container.extension)
            ffmpeg.run(
                FFmpegCommands.convert(input, out, spec, stats),
                onProgress,
            )
            listOf(out)
        }

        is ProcessingSpec.Compress -> {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, spec.container.extension)
            ffmpeg.run(FFmpegCommands.compress(input, out, spec, stats), onProgress)
            listOf(out)
        }

        is ProcessingSpec.Remux -> {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, spec.container.extension)
            ffmpeg.run(
                FFmpegCommands.remux(input, out, spec.container, info.durationMs),
                onProgress,
            )
            listOf(out)
        }

        is ProcessingSpec.VideoToGif -> {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, "gif")
            ffmpeg.run(
                FFmpegCommands.videoToGif(input, out, spec, info.durationMs),
                onProgress,
            )
            listOf(out)
        }

        is ProcessingSpec.GifToVideo -> {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, spec.container.extension)
            ffmpeg.run(
                FFmpegCommands.gifToVideo(input, out, spec, info.durationMs),
                onProgress,
            )
            listOf(out)
        }

        is ProcessingSpec.Slideshow -> {
            val out = outputFile(dir, job, if (spec.outputGif) "gif" else "mp4")
            val frames = slideshowPreparer.prepare(
                images = job.inputs.map { it.uri },
                directory = File(dir, "frames"),
                targetWidth = spec.width,
            ) { fraction, stage -> onProgress(fraction * 0.2f, stage) }
            val command = FFmpegCommands.slideshow(frames.directory, out, frames.count, spec)
            ffmpeg.run(command) { fraction, stage ->
                onProgress(0.2f + fraction * 0.8f, stage)
            }
            listOf(out)
        }

        is ProcessingSpec.Split -> {
            val input = materialize(job, dir)
            val parts = FFmpegCommands.split(input, dir, spec, info.durationMs)
            if (parts.isEmpty()) {
                throw ProcessingException.EngineFailed("the clip is too short to split")
            }
            ffmpeg.runAll(parts, onProgress)
            parts.flatMap { it.outputs }
        }

        is ProcessingSpec.FrameRate -> {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, Container.MP4.extension)
            ffmpeg.run(
                FFmpegCommands.frameRate(input, out, spec, info.durationMs, info.hasAudio),
                onProgress,
            )
            listOf(out)
        }

        // ------------------------------------------------------------------ audio

        is ProcessingSpec.Audio -> {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, spec.format.extension)
            val command = when (spec.mode) {
                AudioMode.EXTRACT ->
                    FFmpegCommands.extractAudio(input, out, spec.format, info.durationMs)

                AudioMode.MUTE ->
                    FFmpegCommands.mute(input, out, info.durationMs)

                AudioMode.VOLUME ->
                    FFmpegCommands.setVolume(
                        input, out, spec.volume, info.durationMs, info.hasAudio,
                    )

                AudioMode.REPLACE_MUSIC -> {
                    val music = secondaryInput(job, dir, spec.musicUri)
                    FFmpegCommands.addMusic(
                        input, music, out, spec, info.durationMs, info.hasAudio,
                    )
                }
            }
            ffmpeg.run(command, onProgress)
            listOf(out)
        }

        // ------------------------------------------------------- text / image overlays

        is ProcessingSpec.TextOverlay -> {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, Container.MP4.extension)
            val caption = overlayRenderer.renderText(
                spec,
                info.displayWidth,
                info.displayHeight,
                File(dir, "caption.png"),
            )
            ffmpeg.run(
                FFmpegCommands.overlayImage(
                    input = input,
                    overlay = caption,
                    output = out,
                    xFraction = spec.xFraction,
                    yFraction = spec.yFraction,
                    widthFraction = 0f,
                    startMs = spec.startMs,
                    endMs = spec.endMs,
                    durationMs = info.durationMs,
                    label = spec.operationLabel,
                ),
                onProgress,
            )
            listOf(out)
        }

        is ProcessingSpec.ImageWatermark -> {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, Container.MP4.extension)
            val logo = overlayRenderer.renderImage(
                spec,
                info.displayWidth,
                info.displayHeight,
                File(dir, "watermark.png"),
            )
            ffmpeg.run(
                FFmpegCommands.overlayImage(
                    input = input,
                    overlay = logo,
                    output = out,
                    xFraction = spec.xFraction,
                    yFraction = spec.yFraction,
                    widthFraction = spec.sizeFraction,
                    startMs = spec.startMs,
                    endMs = spec.endMs,
                    durationMs = info.durationMs,
                    label = spec.operationLabel,
                ),
                onProgress,
            )
            listOf(out)
        }

        is ProcessingSpec.Blur -> {
            val input = materialize(job, dir)
            val out = outputFile(dir, job, Container.MP4.extension)
            ffmpeg.run(
                FFmpegCommands.maskRegion(
                    input, out, spec, info.displayWidth, info.displayHeight, info.durationMs,
                ),
                onProgress,
            )
            listOf(out)
        }

        // ---------------------------------------------------------------- subtitles

        is ProcessingSpec.Subtitles -> {
            val input = materialize(job, dir)
            when (spec.mode) {
                SubtitleMode.EXTRACT -> {
                    val out = outputFile(dir, job, "srt")
                    ffmpeg.run(
                        FFmpegCommands.extractSubtitles(input, out, info.durationMs),
                        onProgress,
                    )
                    listOf(out)
                }

                else -> {
                    val subtitles = secondaryInput(job, dir, spec.subtitleUri)
                    val out = outputFile(dir, job, Container.MP4.extension)
                    val command = if (spec.mode == SubtitleMode.ATTACH) {
                        FFmpegCommands.attachSubtitles(
                            input, subtitles, out, Container.MP4, info.durationMs,
                        )
                    } else {
                        FFmpegCommands.burnSubtitles(
                            input, subtitles, out, spec, info.durationMs,
                        )
                    }
                    ffmpeg.run(command, onProgress)
                    listOf(out)
                }
            }
        }
    }

    // ------------------------------------------------------------------------- helpers

    /** MP4/MOV + H.264 + AAC is exactly what MediaCodec exports natively. */
    private fun canUseMedia3(spec: ProcessingSpec.Convert): Boolean =
        (spec.container == Container.MP4 || spec.container == Container.MOV) &&
            spec.videoCodec == VideoCodec.H264 &&
            (spec.audioCodec == AudioCodec.AAC || spec.audioCodec == AudioCodec.COPY ||
                spec.audioCodec == AudioCodec.NONE) &&
            spec.videoBitrateKbps == null &&
            spec.maxWidth == null

    private suspend fun probeInput(job: VideoJob): VideoInfo {
        val primary = job.input
        return try {
            probe.probe(primary.uri, primary.displayName)
        } catch (error: ProcessingException) {
            throw error
        } catch (error: Throwable) {
            throw ProcessingException.CorruptedInput(primary.displayName)
        }
    }

    private suspend fun materialize(job: VideoJob, dir: File): File =
        workspace.materialize(dir, job.input.uri, job.input.displayName, 0)

    /** Second input of a job (subtitle file, background music) or an explicit Uri. */
    private suspend fun secondaryInput(job: VideoJob, dir: File, uri: Uri?): File {
        val extra: JobInput? = job.inputs.getOrNull(1)
        val source = extra?.uri ?: uri
            ?: throw ProcessingException.InputUnavailable("the selected file")
        val name = extra?.displayName
            ?: source.lastPathSegment
            ?: "file"
        return workspace.materialize(dir, source, name, 1)
    }

    private fun outputFile(dir: File, job: VideoJob, extension: String): File =
        workspace.outputFile(dir, "${baseName(job.input.displayName)}_${job.toolId}.$extension")

    private fun baseName(displayName: String): String =
        displayName.substringBeforeLast('.', displayName)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
            .ifBlank { "video" }
            .take(50)

    private fun toOutputFile(job: VideoJob, spec: ProcessingSpec, file: File): OutputFile {
        val name = if (spec is ProcessingSpec.Split) {
            "${baseName(job.input.displayName)}_part${file.name.removePrefix("part_")}"
        } else {
            file.name
        }
        return OutputFile(
            uri = Uri.fromFile(file),
            displayName = name,
            sizeBytes = file.length(),
            mimeType = FFmpegCommands.outputMimeType(spec),
            cachePath = file.absolutePath,
        )
    }

    private fun toStats(info: VideoInfo): SourceStats = SourceStats(
        sizeBytes = info.sizeBytes,
        durationMs = info.durationMs,
        width = info.displayWidth,
        height = info.displayHeight,
        frameRate = info.frameRate,
        hasAudio = info.hasAudio,
        audioBitrateKbps = if (info.hasAudio) 128 else 0,
    )

    /** Refuses to start an export the device cannot hold - a friendly error beats a mid-run crash. */
    private fun preflight(spec: ProcessingSpec, stats: SourceStats) {
        val available = publisher.availableBytes()
        if (available <= 0L) return
        val estimate = OutputEstimator.estimate(spec, stats)
        if (estimate.sizeBytes <= 0L) return
        if (!OutputEstimator.fitsIn(available, estimate.sizeBytes)) {
            throw ProcessingException.NotEnoughSpace(
                requiredBytes = estimate.sizeBytes,
                availableBytes = available,
            )
        }
    }

    /** Bounds the PNG watermark so the UI can show what will be stamped. */
    fun overlaySize(file: File): Pair<Int, Int> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return bounds.outWidth to bounds.outHeight
    }
}
