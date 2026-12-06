package com.example.toolbox.data.engine.ffmpeg

import com.example.toolbox.domain.model.AudioCodec
import com.example.toolbox.domain.model.AudioFormat
import com.example.toolbox.domain.model.AudioMode
import com.example.toolbox.domain.model.Container
import com.example.toolbox.domain.model.ProcessingSpec
import com.example.toolbox.domain.model.QualityPreset
import com.example.toolbox.domain.model.SplitMode
import com.example.toolbox.domain.model.SubtitleMode
import com.example.toolbox.domain.model.SubtitleStyle
import com.example.toolbox.domain.model.VideoCodec
import com.example.toolbox.domain.usecase.SourceStats
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/** One FFmpeg invocation. [args] does **not** contain the `ffmpeg` binary name. */
data class FfmpegCommand(
    val args: List<String>,
    /** Stage label shown in the UI / notification while this step runs. */
    val label: String,
    /** How much media time this step walks through - drives the progress percentage. */
    val durationMs: Long,
    /** Files this step must produce. */
    val outputs: List<File> = emptyList(),
)

/**
 * Builds FFmpeg argument lists. Pure functions (no Android, no FFmpeg-Kit) so every command
 * can be asserted in unit tests - see `FFmpegCommandsTest`.
 */
object FFmpegCommands {

    // --------------------------------------------------------------------------- helpers

    private fun t(millis: Long): String =
        String.format(Locale.US, "%.3f", millis.coerceAtLeast(0) / 1000.0)

    private fun n(value: Float): String = String.format(Locale.US, "%.3f", value)

    /** yuv420p encoders need even dimensions. */
    fun even(value: Int): Int = (value / 2 * 2).coerceAtLeast(2)

    fun head(input: File): List<String> = listOf("-y", "-i", input.path)

    /** libx264 encode settings used almost everywhere. */
    private fun x264(crf: Int, preset: String = "veryfast"): List<String> = listOf(
        "-c:v", "libx264",
        "-preset", preset,
        "-crf", crf.toString(),
        "-pix_fmt", "yuv420p",
    )

    private fun aac(kbps: Int = 128): List<String> =
        listOf("-c:a", "aac", "-b:a", "${kbps.coerceIn(32, 512)}k")

    fun formatArgs(container: Container): List<String> = when (container) {
        Container.MP4 -> listOf("-f", "mp4", "-movflags", "+faststart")
        Container.MOV -> listOf("-f", "mov")
        Container.WEBM -> listOf("-f", "webm")
        Container.MKV -> listOf("-f", "matroska")
        Container.AVI -> listOf("-f", "avi")
        Container.GIF -> listOf("-f", "gif")
    }

    /** FFmpeg's `atempo` only accepts 0.5..2.0 per instance, so chain it. */
    fun atempoChain(speed: Float): String {
        var remaining = speed.coerceIn(0.01f, 8f)
        val parts = mutableListOf<Float>()
        if (remaining >= 1f) {
            while (remaining > 2.0f) {
                parts.add(2f)
                remaining /= 2f
            }
            parts.add(remaining)
        } else {
            while (remaining < 0.5f) {
                parts.add(0.5f)
                remaining /= 0.5f
            }
            parts.add(remaining)
        }
        return parts.joinToString(",") { "atempo=${n(it)}" }
    }

    /** `-ss`/`-t` pair that cuts [startMs, endMs] out of the source. */
    private fun seekArgs(startMs: Long, endMs: Long): List<String> {
        val duration = (endMs - startMs).coerceAtLeast(100L)
        return listOf("-ss", t(startMs), "-t", t(duration))
    }

    // ----------------------------------------------------------------------------- trim

    fun trim(
        input: File,
        output: File,
        startMs: Long,
        endMs: Long,
    ): FfmpegCommand {
        val duration = (endMs - startMs).coerceAtLeast(100L)
        val args = listOf("-y") + seekArgs(startMs, endMs) +
            listOf("-i", input.path) +
            x264(crf = 18, preset = "veryfast") + aac(128) +
            formatArgs(Container.MP4) + listOf(output.path)
        return FfmpegCommand(args, "Cutting segment", duration, listOf(output))
    }

    // ---------------------------------------------------------------------------- split

    /** Computes the cut ranges for a split job. */
    fun splitRanges(spec: ProcessingSpec.Split, durationMs: Long): List<Pair<Long, Long>> {
        val safeDuration = durationMs.coerceAtLeast(0)
        if (safeDuration <= 0) return emptyList()
        return when (spec.mode) {
            SplitMode.EQUAL_PARTS -> {
                val parts = spec.parts.coerceIn(2, 20)
                val partSize = safeDuration / parts
                (0 until parts).map { index ->
                    val start = index * partSize
                    val end = if (index == parts - 1) safeDuration else (index + 1) * partSize
                    start to end
                }
            }

            SplitMode.CUSTOM_TIMESTAMPS -> {
                val cuts = spec.timestampsMs.filter { it in 1 until safeDuration }.distinct().sorted()
                (listOf(0L) + cuts + safeDuration).zipWithNext()
            }

            SplitMode.FIXED_DURATION -> {
                val step = spec.timestampsMs.firstOrNull() ?: 5_000L
                val safeStep = step.coerceAtLeast(1_000L)
                generateSequence(0L) { it + safeStep }
                    .takeWhile { it < safeDuration }
                    .map { start -> start to minOf(start + safeStep, safeDuration) }
                    .toList()
            }
        }
    }

    fun split(input: File, outputDir: File, spec: ProcessingSpec.Split, durationMs: Long): List<FfmpegCommand> =
        splitRanges(spec, durationMs).mapIndexed { index, (start, end) ->
            val output = File(outputDir, "part_${index + 1}.mp4")
            trim(input, output, start, end).copy(label = "Cutting part ${index + 1}")
        }

    // ---------------------------------------------------------------------------- merge

    /** Writes the concat demuxer list file. */
    fun writeConcatList(listFile: File, inputs: List<File>, segmentDurationMs: Long? = null): File {
        val body = buildString {
            inputs.forEach { file ->
                append("file '")
                append(file.path.replace("'", "'\\''"))
                append("'\n")
                segmentDurationMs?.let {
                    append("duration ")
                    append(t(it))
                    append('\n')
                }
            }
            if (segmentDurationMs != null && inputs.isNotEmpty()) {
                // The concat demuxer ignores the last duration, so repeat the last file.
                append("file '")
                append(inputs.last().path.replace("'", "'\\''"))
                append("'\n")
            }
        }
        listFile.parentFile?.mkdirs()
        listFile.writeText(body)
        return listFile
    }

    fun concat(
        listFile: File,
        output: File,
        reEncode: Boolean,
        durationMs: Long,
    ): FfmpegCommand {
        val args = buildList {
            add("-y")
            add("-f"); add("concat"); add("-safe"); add("0"); add("-i"); add(listFile.path)
            if (reEncode) {
                addAll(x264(crf = 19))
                addAll(aac(160))
                addAll(formatArgs(Container.MP4))
            } else {
                addAll(listOf("-c", "copy"))
                addAll(formatArgs(Container.MP4))
            }
            add(output.path)
        }
        return FfmpegCommand(
            args,
            if (reEncode) "Joining clips (re-encoding)" else "Joining clips (stream copy)",
            durationMs,
            listOf(output),
        )
    }

    // ------------------------------------------------------------------- geometry

    fun geometry(
        input: File,
        output: File,
        spec: ProcessingSpec.Crop,
        frameWidth: Int,
        frameHeight: Int,
        durationMs: Long,
    ): FfmpegCommand {
        val filters = mutableListOf<String>()

        when (((spec.rotationDegrees % 360) + 360) % 360) {
            90 -> filters += "transpose=1"
            180 -> filters += "hflip,vflip"
            270 -> filters += "transpose=2"
        }
        if (spec.flipHorizontal) filters += "hflip"
        if (spec.flipVertical) filters += "vflip"

        if (spec.widthFraction < 1f || spec.heightFraction < 1f) {
            val safeWidth = frameWidth.coerceAtLeast(2)
            val safeHeight = frameHeight.coerceAtLeast(2)
            val cropWidth = even((safeWidth * spec.widthFraction).roundToInt())
            val cropHeight = even((safeHeight * spec.heightFraction).roundToInt())
            val cropX = even((safeWidth * spec.xFraction).roundToInt())
            val cropY = even((safeHeight * spec.yFraction).roundToInt())
            filters += "crop=$cropWidth:$cropHeight:$cropX:$cropY"
        }

        val targetWidth = spec.targetWidth
        val targetHeight = spec.targetHeight
        when {
            targetWidth != null && targetHeight != null ->
                filters += "scale=${even(targetWidth)}:${even(targetHeight)}"
            targetWidth != null -> filters += "scale=${even(targetWidth)}:-2"
            targetHeight != null -> filters += "scale=-2:${even(targetHeight)}"
        }

        if (filters.isEmpty()) filters += "null"

        val args = head(input) +
            listOf("-vf", filters.joinToString(",")) +
            x264(crf = 18) + aac(128) + formatArgs(Container.MP4) + listOf(output.path)
        return FfmpegCommand(args, "Reframing", durationMs, listOf(output))
    }

    // ------------------------------------------------------------------ speed / reverse

    fun speed(
        input: File,
        output: File,
        spec: ProcessingSpec.Speed,
        durationMs: Long,
        hasAudio: Boolean,
    ): FfmpegCommand {
        val speed = spec.speed.coerceIn(0.25f, 4f)
        val filters = mutableListOf<String>()
        if (speed != 1f) filters += "setpts=PTS/${n(speed)}"
        if (spec.reverse) filters += "reverse"

        val args = buildList {
            addAll(head(input))
            if (filters.isNotEmpty()) {
                add("-vf"); add(filters.joinToString(","))
            }
            if (hasAudio) {
                val audio = mutableListOf<String>()
                if (speed != 1f) audio += atempoChain(speed)
                if (spec.reverse) audio += "areverse"
                if (audio.isNotEmpty()) {
                    add("-af"); add(audio.joinToString(","))
                }
            } else {
                add("-an")
            }
            addAll(x264(crf = 20))
            if (hasAudio) addAll(aac(128)) else add("-an")
            addAll(formatArgs(Container.MP4))
            add(output.path)
        }
        val label = if (spec.reverse) "Reversing playback" else "Changing playback speed"
        return FfmpegCommand(args, label, durationMs, listOf(output))
    }

    /** Reversing buffers whole frames in RAM, so long clips are reversed in 10 s chunks. */
    fun reverseChunks(
        input: File,
        workDir: File,
        durationMs: Long,
        hasAudio: Boolean,
        finalOutput: File,
    ): List<FfmpegCommand> {
        val total = durationMs.coerceAtLeast(0)
        if (total <= 10_000L) {
            val output = finalOutput
            return listOf(
                speed(
                    input = input,
                    output = output,
                    spec = ProcessingSpec.Speed(speed = 1f, reverse = true),
                    durationMs = total,
                    hasAudio = hasAudio,
                ),
            )
        }

        val chunkMs = 10_000L
        val chunks = ((total + chunkMs - 1) / chunkMs).toInt().coerceAtLeast(1)
        val partFiles = (0 until chunks).map { index ->
            File(workDir, "reverse_%03d.mp4".format(Locale.US, index))
        }
        partFiles.forEach { if (it.exists()) it.delete() }

        val commands = (0 until chunks).map { index ->
            val start = index * chunkMs
            val end = minOf(start + chunkMs, total)
            val args = buildList {
                add("-y")
                addAll(seekArgs(start, end))
                add("-i"); add(input.path)
                add("-vf"); add("reverse")
                if (hasAudio) {
                    add("-af"); add("areverse")
                } else {
                    add("-an")
                }
                addAll(x264(crf = 18, preset = "ultrafast"))
                if (hasAudio) addAll(aac(128)) else add("-an")
                addAll(formatArgs(Container.MP4))
                add(partFiles[index].path)
            }
            FfmpegCommand(args, "Reversing part ${index + 1} of $chunks", end - start, listOf(partFiles[index]))
        }

        val listFile = writeConcatList(File(workDir, "reverse_list.txt"), partFiles)
        val concatCommand = concat(listFile, finalOutput, reEncode = false, durationMs = total)
            .copy(label = "Reassembling reversed clip")

        return commands + concatCommand
    }

    // ------------------------------------------------------------- frame rate & colour

    fun frameRate(
        input: File,
        output: File,
        spec: ProcessingSpec.FrameRate,
        durationMs: Long,
        hasAudio: Boolean,
    ): FfmpegCommand {
        val filters = mutableListOf<String>()
        filters += "fps=${spec.fps.coerceIn(1, 120)}"
        if (spec.hasColorAdjustment) {
            filters += "eq=brightness=${n(spec.brightness.coerceIn(-1f, 1f))}" +
                ":contrast=${n(spec.contrast.coerceIn(0f, 3f))}" +
                ":saturation=${n(spec.saturation.coerceIn(0f, 3f))}"
        }
        val args = buildList {
            addAll(head(input))
            add("-vf"); add(filters.joinToString(","))
            addAll(x264(crf = 19))
            if (hasAudio) addAll(aac(128)) else add("-an")
            addAll(formatArgs(Container.MP4))
            add(output.path)
        }
        val label = if (spec.hasColorAdjustment) "Setting frame rate & colour" else "Setting frame rate"
        return FfmpegCommand(args, label, durationMs, listOf(output))
    }

    /** Compresses with either a hard target size or a quality preset. */
    fun compress(
        input: File,
        output: File,
        spec: ProcessingSpec.Compress,
        source: SourceStats?,
    ): FfmpegCommand {
        val preset: QualityPreset = spec.preset
        val durationMs = source?.durationMs ?: 0L
        val hasAudio = source?.hasAudio ?: true

        val args = buildList {
            addAll(head(input))
            if (preset.maxWidth > 0 && (source == null || source.width > preset.maxWidth)) {
                add("-vf")
                add("scale=${even(preset.maxWidth)}:-2:flags=lanczos")
            }
            spec.targetBytes?.let { target ->
                val kbps = targetBitrateKbps(target, durationMs, preset.audioKbps, hasAudio)
                addAll(listOf("-c:v", "libx264", "-preset", "veryfast"))
                addAll(listOf("-b:v", "${kbps}k", "-maxrate", "${(kbps * 1.4).roundToInt()}k", "-bufsize", "${kbps * 2}k"))
                add("-pix_fmt"); add("yuv420p")
            } ?: run {
                addAll(x264(crf = preset.crf))
            }
            if (hasAudio) {
                addAll(aac(if (spec.targetBytes != null) 48 else preset.audioKbps))
            } else {
                add("-an")
            }
            addAll(formatArgs(spec.container))
            add(output.path)
        }

        val label = if (spec.targetBytes != null) {
            "Compressing to ${com.example.toolbox.core.util.FormatUtils.formatBytes(spec.targetBytes)}"
        } else {
            "Compressing · ${preset.label}"
        }
        return FfmpegCommand(args, label, durationMs, listOf(output))
    }

    // ------------------------------------------------------------------- convert / remux

    fun convert(
        input: File,
        output: File,
        spec: ProcessingSpec.Convert,
        source: SourceStats?,
    ): FfmpegCommand {
        val args = buildList {
            addAll(head(input))
            when (spec.videoCodec) {
                VideoCodec.COPY -> addAll(listOf("-c:v", "copy"))
                VideoCodec.H265 -> addAll(listOf("-c:v", "libx265", "-preset", "veryfast", "-crf", "24", "-pix_fmt", "yuv420p"))
                VideoCodec.VP9 -> addAll(listOf("-c:v", "libvpx-vp9", "-b:v", "0", "-crf", "34", "-row-mt", "1"))
                VideoCodec.AV1 -> addAll(listOf("-c:v", "libaom-av1", "-crf", "34", "-cpu-used", "6"))
                else -> addAll(x264(crf = 20))
            }
            spec.videoBitrateKbps?.let {
                addAll(listOf("-b:v", "${it}k", "-maxrate", "${(it * 1.5).roundToInt()}k", "-bufsize", "${it * 2}k"))
            }
            spec.maxWidth?.let {
                addAll(listOf("-vf", "scale=${even(it)}:-2"))
            }
            when {
                spec.removeAudio -> add("-an")
                spec.audioCodec == AudioCodec.COPY -> addAll(listOf("-c:a", "copy"))
                spec.audioCodec == AudioCodec.NONE -> add("-an")
                else -> addAll(
                    when (spec.audioCodec) {
                        AudioCodec.OPUS -> listOf("-c:a", "libopus", "-b:a", "128k")
                        AudioCodec.MP3 -> listOf("-c:a", "libmp3lame", "-b:a", "192k")
                        else -> aac(if (source != null && source.audioBitrateKbps > 0) 128 else 128)
                    },
                )
            }
            addAll(formatArgs(spec.container))
            add(output.path)
        }
        return FfmpegCommand(
            args,
            "Transcoding to ${spec.container.label}",
            source?.durationMs ?: 0L,
            listOf(output),
        )
    }

    fun remux(
        input: File,
        output: File,
        container: Container,
        durationMs: Long,
    ): FfmpegCommand {
        val args = listOf("-y", "-i", input.path, "-map", "0:v", "-map", "0:a?", "-c", "copy") +
            formatArgs(container) + listOf(output.path)
        return FfmpegCommand(args, "Remuxing to ${container.label}", durationMs, listOf(output))
    }

    // ------------------------------------------------------------------------- GIF

    fun videoToGif(
        input: File,
        output: File,
        spec: ProcessingSpec.VideoToGif,
        durationMs: Long,
    ): FfmpegCommand {
        val width = spec.width.coerceIn(64, 1920)
        val filter = buildString {
            append("fps=${spec.fps.coerceIn(1, 50)}")
            append(",scale=$width:-2:flags=lanczos")
            append(",split[s0][s1]")
            append(";[s0]palettegen=max_colors=${spec.paletteColors.coerceIn(2, 256)}:stats_mode=diff[p]")
            append(";[s1][p]paletteuse=dither=bayer:bayer_scale=4[v]")
        }
        val args = buildList {
            addAll(head(input))
            add("-filter_complex"); add(filter)
            add("-map"); add("[v]")
            add("-loop"); add(if (spec.loop) "0" else "-1")
            add(output.path)
        }
        return FfmpegCommand(args, "Rendering GIF", durationMs, listOf(output))
    }

    fun gifToVideo(
        input: File,
        output: File,
        spec: ProcessingSpec.GifToVideo,
        durationMs: Long,
    ): FfmpegCommand {
        val args = head(input) +
            listOf(
                "-vf", "fps=${spec.fps.coerceIn(1, 60)},format=yuv420p",
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "20",
            ) +
            formatArgs(spec.container) + listOf(output.path)
        return FfmpegCommand(args, "Converting GIF", durationMs, listOf(output))
    }

    // --------------------------------------------------------------------- slideshow

    /**
     * [frames] must already be normalized to identical dimensions and named `img_00000.jpg`,
     * `img_00001.jpg`, ... (see `SlideshowPreparer`).
     */
    fun slideshow(
        frameDir: File,
        output: File,
        frameCount: Int,
        spec: ProcessingSpec.Slideshow,
    ): FfmpegCommand {
        val frameDurationSeconds = (spec.frameDurationMs.coerceAtLeast(200L)) / 1000.0
        val inputFramerate = 1.0 / frameDurationSeconds
        val pattern = File(frameDir, "img_%05d.jpg").path
        val width = even(spec.width)
        val filters = mutableListOf<String>()
        if (!spec.outputGif) {
            filters += "fps=${spec.fps.coerceIn(1, 60)}"
            filters += "format=yuv420p"
        }

        val args = buildList {
            add("-y")
            add("-framerate"); add(String.format(Locale.US, "%.6f", inputFramerate))
            add("-i"); add(pattern)
            if (spec.outputGif) {
                add("-filter_complex")
                add(
                    "fps=${spec.fps.coerceIn(1, 50)},scale=$width:-2:flags=lanczos,split[s0][s1]" +
                        ";[s0]palettegen=stats_mode=diff[p];[s1][p]paletteuse=dither=bayer:bayer_scale=4[v]",
                )
                add("-map"); add("[v]")
            } else {
                if (filters.isNotEmpty()) {
                    add("-vf"); add(filters.joinToString(","))
                }
                addAll(x264(crf = 20))
                addAll(formatArgs(Container.MP4))
            }
            add(output.path)
        }
        val seconds = frameCount * frameDurationSeconds
        return FfmpegCommand(
            args,
            "Assembling slideshow",
            (seconds * 1000).toLong(),
            listOf(output),
        )
    }

    // ------------------------------------------------------------------------- audio

    fun extractAudio(
        input: File,
        output: File,
        format: AudioFormat,
        durationMs: Long,
    ): FfmpegCommand {
        val codec = when (format) {
            AudioFormat.MP3 -> listOf("-c:a", "libmp3lame", "-b:a", "192k")
            AudioFormat.M4A -> listOf("-c:a", "aac", "-b:a", "192k")
            AudioFormat.WAV -> listOf("-c:a", "pcm_s16le")
            AudioFormat.OPUS -> listOf("-c:a", "libopus", "-b:a", "96k")
        }
        val args = head(input) + listOf("-vn", "-sn") + codec + listOf("-f", format.extension, output.path)
        return FfmpegCommand(args, "Extracting ${format.label} audio", durationMs, listOf(output))
    }

    fun setVolume(
        input: File,
        output: File,
        volume: Float,
        durationMs: Long,
        hasAudio: Boolean,
    ): FfmpegCommand {
        val args = buildList {
            addAll(head(input))
            if (hasAudio && volume != 1f) {
                add("-af"); add("volume=${n(volume.coerceIn(0f, 4f))}")
            }
            if (hasAudio) addAll(aac(192)) else add("-an")
            addAll(listOf("-c:v", "copy"))
            addAll(formatArgs(Container.MP4))
            add(output.path)
        }
        return FfmpegCommand(args, "Adjusting volume", durationMs, listOf(output))
    }

    fun mute(input: File, output: File, durationMs: Long): FfmpegCommand {
        val args = head(input) + listOf("-an", "-c:v", "copy") +
            formatArgs(Container.MP4) + listOf(output.path)
        return FfmpegCommand(args, "Muting audio", durationMs, listOf(output))
    }

    fun addMusic(
        input: File,
        music: File,
        output: File,
        spec: ProcessingSpec.Audio,
        durationMs: Long,
        hasAudio: Boolean,
    ): FfmpegCommand {
        val args = buildList {
            addAll(head(input))
            addAll(listOf("-i", music.path))
            if (spec.replaceOriginalAudio || !hasAudio) {
                addAll(listOf("-map", "0:v", "-map", "1:a", "-c:v", "copy"))
                addAll(aac(192))
                add("-t"); add(t(durationMs))
            } else {
                val delay = spec.musicOffsetMs.coerceAtLeast(0)
                val graph = buildString {
                    append("[0:a]volume=${n((1f - spec.musicVolume).coerceIn(0f, 1f))}[a0];")
                    append("[1:a]volume=${n(spec.musicVolume.coerceIn(0f, 2f))}")
                    if (delay > 0) append(",adelay=$delay:all=1")
                    append("[a1];[a0][a1]amix=inputs=2:duration=first:dropout_transition=0[a]")
                }
                add("-filter_complex"); add(graph)
                addAll(listOf("-map", "0:v", "-map", "[a]", "-c:v", "copy"))
                addAll(aac(192))
            }
            addAll(formatArgs(Container.MP4))
            add(output.path)
        }
        return FfmpegCommand(args, spec.operationLabel, durationMs, listOf(output))
    }

    // --------------------------------------------------------------- overlays / masks

    /**
     * Stamps a pre-rendered RGBA PNG (text or logo) onto the video.
     * [xFraction]/[yFraction] are the *center* of the overlay in 0..1 space.
     */
    fun overlayImage(
        input: File,
        overlay: File,
        output: File,
        xFraction: Float,
        yFraction: Float,
        widthFraction: Float,
        startMs: Long,
        endMs: Long,
        durationMs: Long,
        label: String,
    ): FfmpegCommand {
        // W-w*main_w/2 style expressions keep the watermark anchored after any scaling.
        val x = "(main_w-overlay_w)*${n(xFraction)}"
        val y = "(main_h-overlay_h)*${n(yFraction)}"
        val enable = enableExpression(startMs, endMs, durationMs)
        val filter = "overlay=x=$x:y=$y" + (if (enable != null) ":enable='$enable'" else "")
        val args = buildList {
            addAll(head(input))
            add("-i"); add(overlay.path)
            add("-filter_complex"); add("[0:v][1:v]$filter[v]")
            add("-map"); add("[v]")
            add("-map"); add("0:a?")
            addAll(x264(crf = 18))
            addAll(aac(128))
            addAll(formatArgs(Container.MP4))
            add(output.path)
        }
        return FfmpegCommand(args, label, durationMs, listOf(output))
    }

    /** `between(t,s,e)` with `-1` end meaning "until the end of the clip". */
    fun enableExpression(startMs: Long, endMs: Long, durationMs: Long): String? {
        if (startMs <= 0 && endMs < 0) return null
        val start = (startMs.coerceAtLeast(0)) / 1000.0
        val end = if (endMs < 0) (durationMs.coerceAtLeast(0) / 1000.0) else endMs / 1000.0
        if (end <= start) return null
        return "between(t,${n(start.toFloat())},${n(end.toFloat())})"
    }

    /** Blurs or pixelates a rectangle (face, plate, logo, hardcoded subtitle). */
    fun maskRegion(
        input: File,
        output: File,
        spec: ProcessingSpec.Blur,
        frameWidth: Int,
        frameHeight: Int,
        durationMs: Long,
    ): FfmpegCommand {
        val safeWidth = frameWidth.coerceAtLeast(2)
        val safeHeight = frameHeight.coerceAtLeast(2)
        val w = even((safeWidth * spec.widthFraction).roundToInt())
        val h = even((safeHeight * spec.heightFraction).roundToInt())
        val x = even((safeWidth * spec.xFraction).roundToInt())
        val y = even((safeHeight * spec.yFraction).roundToInt())
        val strength = spec.strength.coerceIn(1, 50)

        val masked = if (spec.style == com.example.toolbox.domain.model.BlurStyle.PIXELATE) {
            val block = (strength / 3).coerceIn(2, 40)
            "crop=$w:$h:$x:$y,scale=iw/$block:ih/$block:flags=area,scale=iw*$block:ih*$block:flags=neighbor"
        } else {
            "crop=$w:$h:$x:$y,boxblur=$strength:3"
        }

        val enable = enableExpression(spec.startMs, spec.endMs, durationMs)
        val overlayFilter = "overlay=x=$x:y=$y" + (if (enable != null) ":enable='$enable'" else "")
        val graph = "[0:v]split[base][src];[src]$masked[bl];[base][bl]$overlayFilter[v]"

        val args = head(input) +
            listOf("-filter_complex", graph, "-map", "[v]", "-map", "0:a?") +
            x264(crf = 18) + aac(128) + formatArgs(Container.MP4) + listOf(output.path)
        return FfmpegCommand(args, spec.operationLabel, durationMs, listOf(output))
    }

    // -------------------------------------------------------------------- subtitles

    fun burnSubtitles(
        input: File,
        subtitleFile: File,
        output: File,
        spec: ProcessingSpec.Subtitles,
        durationMs: Long,
    ): FfmpegCommand {
        val style = when (spec.style) {
            SubtitleStyle.WHITE -> "FontSize=${(spec.fontSizeFraction * 100).roundToInt()},PrimaryColour=&H00FFFFFF,OutlineColour=&H80000000,BorderStyle=1,Outline=2"
            SubtitleStyle.WHITESHEEN -> "FontSize=${(spec.fontSizeFraction * 100).roundToInt()},PrimaryColour=&H00FFFFFF,OutlineColour=&H80000000,BackColour=&H60000000,BorderStyle=4,Outline=2"
            SubtitleStyle.YELLOW -> "FontSize=${(spec.fontSizeFraction * 100).roundToInt()},PrimaryColour=&H0000FFFF,OutlineColour=&H80000000,BorderStyle=1,Outline=2"
            SubtitleStyle.BOXED -> "FontSize=${(spec.fontSizeFraction * 100).roundToInt()},PrimaryColour=&H00FFFFFF,BackColour=&HA0000000,BorderStyle=4,Outline=1"
        }
        val subtitlesFilter =
            "subtitles=filename='${subtitleFile.path.replace(":", "\\:")}'" +
                ":force_style='$style'"

        val args = head(input) +
            listOf("-vf", subtitlesFilter) +
            x264(crf = 19) + aac(128) + formatArgs(Container.MP4) + listOf(output.path)
        return FfmpegCommand(args, spec.operationLabel, durationMs, listOf(output))
    }

    fun attachSubtitles(
        input: File,
        subtitleFile: File,
        output: File,
        container: Container,
        durationMs: Long,
    ): FfmpegCommand {
        val subtitleCodec = if (container == Container.MP4 || container == Container.MOV) {
            listOf("-c:s", "mov_text")
        } else {
            listOf("-c:s", "srt")
        }
        val args = buildList {
            addAll(head(input))
            add("-i"); add(subtitleFile.path)
            addAll(listOf("-map", "0:v", "-map", "0:a?", "-map", "1:0", "-c", "copy"))
            addAll(subtitleCodec)
            addAll(formatArgs(container))
            add(output.path)
        }
        return FfmpegCommand(args, "Attaching subtitle track", durationMs, listOf(output))
    }

    fun extractSubtitles(
        input: File,
        output: File,
        durationMs: Long,
    ): FfmpegCommand {
        val args = head(input) + listOf("-map", "0:s:0", "-c:s", "srt", output.path)
        return FfmpegCommand(args, "Extracting subtitles", durationMs, listOf(output))
    }

    // ------------------------------------------------------------------- misc helpers

    /** Codec friendly output name + extension for a spec. */
    fun defaultExtension(spec: ProcessingSpec): String = when (spec) {
        is ProcessingSpec.Compress -> spec.container.extension
        is ProcessingSpec.Convert -> spec.container.extension
        is ProcessingSpec.Remux -> spec.container.extension
        is ProcessingSpec.VideoToGif -> "gif"
        is ProcessingSpec.GifToVideo -> spec.container.extension
        is ProcessingSpec.Slideshow -> if (spec.outputGif) "gif" else "mp4"
        is ProcessingSpec.Audio -> spec.format.extension
        is ProcessingSpec.Subtitles -> if (spec.mode == SubtitleMode.EXTRACT) "srt" else "mp4"
        is ProcessingSpec.Split -> "mp4"
        else -> "mp4"
    }

    /** Best guess at the output mime type (used for MediaStore). */
    fun outputMimeType(spec: ProcessingSpec): String = when (spec) {
        is ProcessingSpec.VideoToGif -> "image/gif"
        is ProcessingSpec.Slideshow -> if (spec.outputGif) "image/gif" else "video/mp4"
        is ProcessingSpec.Audio -> spec.format.mime
        is ProcessingSpec.Subtitles -> if (spec.mode == SubtitleMode.EXTRACT) {
            "text/x-srt"
        } else {
            "video/mp4"
        }
        else -> when (val container = containerOf(spec)) {
            Container.MP4 -> "video/mp4"
            Container.MOV -> "video/quicktime"
            Container.WEBM -> "video/webm"
            Container.MKV -> "video/x-matroska"
            Container.AVI -> "video/x-msvideo"
            Container.GIF -> "image/gif"
        }
    }

    private fun containerOf(spec: ProcessingSpec): Container = when (spec) {
        is ProcessingSpec.Compress -> spec.container
        is ProcessingSpec.Convert -> spec.container
        is ProcessingSpec.Remux -> spec.container
        is ProcessingSpec.GifToVideo -> spec.container
        is ProcessingSpec.Slideshow -> if (spec.outputGif) Container.GIF else Container.MP4
        else -> Container.MP4
    }

    /** Suggested bitrate for a "target file size" compression, in kbps. */
    fun targetBitrateKbps(targetBytes: Long, durationMs: Long, audioKbps: Int, hasAudio: Boolean): Int {
        if (durationMs <= 0 || targetBytes <= 0) return 1_500
        // bits / millisecond is numerically the same as kilobit / second.
        val totalKbps = (targetBytes * 8.0 / durationMs).toInt()
        val audio = if (hasAudio) audioKbps else 0
        return (totalKbps - audio).coerceAtLeast(100)
    }
}
