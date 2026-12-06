package com.example.toolbox.domain.usecase

import com.example.toolbox.core.util.FormatUtils
import com.example.toolbox.domain.model.ProcessingSpec
import com.example.toolbox.domain.model.QualityPreset
import kotlin.math.max

/**
 * Everything the estimator needs about an input - kept as plain values so the maths is
 * trivially unit testable (no Android types, no I/O).
 */
data class SourceStats(
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Float,
    val hasAudio: Boolean = true,
    val audioBitrateKbps: Int = 128,
) {
    val seconds: Float get() = if (durationMs > 0) durationMs / 1000f else 0f
    val pixels: Long get() = width.toLong() * height.coerceAtLeast(1)
    val averageBitrateKbps: Long
        get() = if (seconds > 0f) (sizeBytes * 8 / seconds / 1000).toLong() else 0
}

data class EstimateResult(
    val sizeBytes: Long,
    val confidence: Confidence,
    val note: String,
) {
    enum class Confidence { EXACT, HIGH, APPROXIMATE }

    val formatted: String get() = FormatUtils.formatBytes(sizeBytes)

    companion object {
        val Unknown = EstimateResult(0L, Confidence.APPROXIMATE, "Estimate unavailable")
    }
}

/**
 * Estimates the exported size *before* the user commits to a (potentially minutes long)
 * transcode. Heuristics are deliberately conservative: we would rather warn about a big file
 * than promise a tiny one.
 */
object OutputEstimator {

    fun estimate(spec: ProcessingSpec, source: SourceStats?): EstimateResult = when (spec) {
        is ProcessingSpec.Compress -> compress(spec, source)
        is ProcessingSpec.Convert -> convert(spec, source)
        is ProcessingSpec.Remux -> EstimateResult(
            sizeBytes = (source?.sizeBytes ?: 0L),
            confidence = if (source != null) EstimateResult.Confidence.HIGH else EstimateResult.Confidence.APPROXIMATE,
            note = "Stream copy - no quality loss",
        )

        is ProcessingSpec.Trim -> {
            if (source == null || source.durationMs <= 0) {
                EstimateResult.Unknown
            } else {
                val ratio = (spec.durationMs.toFloat() / source.durationMs).coerceIn(0f, 1f)
                EstimateResult(
                    sizeBytes = (source.sizeBytes * ratio).toLong(),
                    confidence = EstimateResult.Confidence.HIGH,
                    note = "Scaled to ${FormatUtils.formatDurationPrecise(spec.durationMs)} of ${FormatUtils.formatDurationPrecise(source.durationMs)}",
                )
            }
        }

        is ProcessingSpec.Speed -> {
            if (source == null) EstimateResult.Unknown else {
                val factor = if (spec.reverse) 1f else (1f / spec.speed.coerceAtLeast(0.01f))
                EstimateResult(
                    sizeBytes = (source.sizeBytes * factor).toLong(),
                    confidence = EstimateResult.Confidence.APPROXIMATE,
                    note = if (spec.reverse) "Same frame count, played backwards"
                    else "Video duration changes with speed",
                )
            }
        }

        is ProcessingSpec.VideoToGif -> {
            val fps = spec.fps.coerceAtLeast(1)
            val width = spec.width.coerceAtLeast(16)
            val src = source
            val height = if (src != null && src.width > 0) {
                (width * src.height.toFloat() / src.width).toInt().coerceAtLeast(1)
            } else width * 9 / 16
            val bytesPerSecond = (width.toLong() * height * fps) / 16
            val seconds = src?.seconds ?: 1f
            EstimateResult(
                sizeBytes = (bytesPerSecond * seconds).toLong(),
                confidence = EstimateResult.Confidence.APPROXIMATE,
                note = "GIF size depends on how much motion the clip has",
            )
        }

        is ProcessingSpec.Audio -> {
            if (source == null || source.durationMs <= 0) EstimateResult.Unknown else {
                val kbps = when (spec.format) {
                    com.example.toolbox.domain.model.AudioFormat.MP3 -> 192
                    com.example.toolbox.domain.model.AudioFormat.M4A -> 128
                    com.example.toolbox.domain.model.AudioFormat.WAV -> 1411
                    com.example.toolbox.domain.model.AudioFormat.OPUS -> 96
                }
                EstimateResult(
                    sizeBytes = (kbps * 1000L * source.durationMs / 8 / 1000),
                    confidence = EstimateResult.Confidence.HIGH,
                    note = "$kbps kbps ${spec.format.label}",
                )
            }
        }

        is ProcessingSpec.Merge -> EstimateResult(
            sizeBytes = source?.sizeBytes ?: 0L,
            confidence = EstimateResult.Confidence.APPROXIMATE,
            note = "Depends on how the clips are joined",
        )

        is ProcessingSpec.Slideshow -> EstimateResult(
            sizeBytes = (spec.width.toLong() * spec.width * spec.fps / 8) *
                ((source?.durationMs ?: 0L).coerceAtLeast(1_000) / 1000) / 4,
            confidence = EstimateResult.Confidence.APPROXIMATE,
            note = "Photo slideshows compress extremely well",
        )

        else -> source?.let {
            EstimateResult(
                sizeBytes = it.sizeBytes,
                confidence = EstimateResult.Confidence.APPROXIMATE,
                note = "Roughly the same as the source",
            )
        } ?: EstimateResult.Unknown
    }

    // --------------------------------------------------------------------------- internals

    private fun compress(spec: ProcessingSpec.Compress, source: SourceStats?): EstimateResult {
        spec.targetBytes?.let { target ->
            return EstimateResult(
                sizeBytes = target,
                confidence = EstimateResult.Confidence.HIGH,
                note = "Target size - the encoder stops close to this value",
            )
        }
        if (source == null || source.durationMs <= 0) return EstimateResult.Unknown

        val preset = spec.preset
        val width = source.width.coerceAtLeast(1)
        val height = source.height.coerceAtLeast(1)
        val fps = if (source.frameRate > 0f) source.frameRate else 30f

        // Encode at most the preset's width, keeping the aspect ratio.
        val outWidth = if (preset.maxWidth == 0) width else minOf(width, preset.maxWidth)
        val outHeight = (height * outWidth.toFloat() / width).toInt().coerceAtLeast(1)

        val videoKbps = videoBitrateFor(outWidth, outHeight, fps, preset.crf)
        val audioKbps = if (source.hasAudio) preset.audioKbps else 0
        val bytes = ((videoKbps + audioKbps) * 1000L * source.durationMs) / 8 / 1000
        return EstimateResult(
            sizeBytes = bytes,
            confidence = EstimateResult.Confidence.APPROXIMATE,
            note = "${outWidth}×${outHeight} · ${videoKbps + audioKbps} kbps",
        )
    }

    private fun convert(spec: ProcessingSpec.Convert, source: SourceStats?): EstimateResult {
        if (source == null) return EstimateResult.Unknown
        if (spec.videoCodec.name == "COPY") {
            return EstimateResult(
                sizeBytes = source.sizeBytes,
                confidence = EstimateResult.Confidence.HIGH,
                note = "Stream copy - identical quality",
            )
        }
        spec.videoBitrateKbps?.let { kbps ->
            val audio = if (spec.removeAudio) 0 else source.audioBitrateKbps
            return EstimateResult(
                sizeBytes = (kbps + audio) * 1000L * source.durationMs / 8 / 1000,
                confidence = EstimateResult.Confidence.HIGH,
                note = "$kbps kbps target bitrate",
            )
        }
        if (source.durationMs <= 0) return EstimateResult.Unknown

        val scale = when (spec.videoCodec) {
            com.example.toolbox.domain.model.VideoCodec.H264 -> 1.0
            com.example.toolbox.domain.model.VideoCodec.H265 -> 0.65
            com.example.toolbox.domain.model.VideoCodec.VP9 -> 0.7
            com.example.toolbox.domain.model.VideoCodec.AV1 -> 0.55
            else -> 1.0
        }
        val maxWidth = spec.maxWidth ?: 0
        val scaleFactor = if (maxWidth in 1 until source.width) {
            (maxWidth.toFloat() / source.width).toDouble()
        } else 1.0
        val bytes = (source.sizeBytes * scale * scaleFactor * scaleFactor).toLong()
        return EstimateResult(
            sizeBytes = bytes,
            confidence = EstimateResult.Confidence.APPROXIMATE,
            note = "≈ ${(scale * 100).toInt()}% of the source for ${spec.videoCodec.label}",
        )
    }

    /**
     * Bits-per-pixel heuristic calibrated against common camera/phone footage:
     * crf 18 (~transparent) .. crf 30 (~very small).
     */
    internal fun videoBitrateFor(width: Int, height: Int, fps: Float, crf: Int): Long {
        val clampedCrf = crf.coerceIn(14, 34)
        val bitsPerPixel = 0.16 * Math.pow(0.82, (clampedCrf - 14).toDouble())
        val safeFps = fps.coerceIn(1f, 120f).toDouble()
        val kbps = (width.toLong() * height * safeFps * bitsPerPixel) / 1000.0
        return max(160L, kbps.toLong())
    }

    /** Free space check used before starting an export. */
    fun fitsIn(bytesAvailable: Long, estimatedBytes: Long): Boolean =
        bytesAvailable >= estimatedBytes * 1.15 + 50L * 1024 * 1024
}
