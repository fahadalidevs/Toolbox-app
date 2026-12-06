package com.example.toolbox.domain.model

import com.example.toolbox.core.util.FormatUtils

/**
 * The complete parameter set of every tool. Exactly one subtype is used per job, which keeps
 * the UI (one panel per subtype), the engines ([com.example.toolbox.domain.engine.VideoProcessor])
 * and the unit tests in sync.
 */
sealed interface ProcessingSpec {

    /** Tool this spec belongs to - drives routing between Media3 and FFmpeg. */
    val toolId: String

    /** Short label used by the foreground service notification. */
    val operationLabel: String

    // ---------------------------------------------------------------- convert & compress

    /** Video Compressor: quality preset or a hard target file size. */
    data class Compress(
        val preset: QualityPreset = QualityPreset.BALANCED,
        val targetBytes: Long? = null,
        val container: Container = Container.MP4,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.COMPRESS
        override val operationLabel: String get() = "Compressing"
    }

    /** Format Converter (also used by the batch transcoder, one job per input). */
    data class Convert(
        val container: Container = Container.MP4,
        val videoCodec: VideoCodec = VideoCodec.H264,
        val audioCodec: AudioCodec = AudioCodec.AAC,
        val maxWidth: Int? = null,
        val videoBitrateKbps: Int? = null,
        val removeAudio: Boolean = false,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.CONVERT
        override val operationLabel: String get() = "Converting"
    }

    /** Lossless container change, no re-encode. */
    data class Remux(val container: Container = Container.MP4) : ProcessingSpec {
        override val toolId: String get() = ToolId.REMUX
        override val operationLabel: String get() = "Remuxing"
    }

    data class VideoToGif(
        val fps: Int = 15,
        val width: Int = 480,
        val paletteColors: Int = 256,
        val loop: Boolean = true,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.VIDEO_TO_GIF
        override val operationLabel: String get() = "Creating GIF"
    }

    data class GifToVideo(
        val fps: Int = 25,
        val container: Container = Container.MP4,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.GIF_TO_VIDEO
        override val operationLabel: String get() = "Converting GIF"
    }

    data class Slideshow(
        val frameDurationMs: Long = 2_000,
        val width: Int = 1280,
        val fps: Int = 30,
        val outputGif: Boolean = false,
        val transitionMs: Int = 0,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.SLIDESHOW
        override val operationLabel: String get() = "Building slideshow"
    }

    // ---------------------------------------------------------------- edit & transform

    data class Trim(val startMs: Long, val endMs: Long) : ProcessingSpec {
        override val toolId: String get() = ToolId.TRIM
        override val operationLabel: String get() = "Trimming"
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0)
    }

    data class Split(
        val mode: SplitMode = SplitMode.EQUAL_PARTS,
        val parts: Int = 2,
        /** Absolute cut points for [SplitMode.CUSTOM_TIMESTAMPS]. */
        val timestampsMs: List<Long> = emptyList(),
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.SPLIT
        override val operationLabel: String get() = "Splitting"
    }

    /** Concatenation - the inputs list of the job holds the clips in order. */
    data class Merge(val reEncode: Boolean = false) : ProcessingSpec {
        override val toolId: String get() = ToolId.MERGE
        override val operationLabel: String get() = "Merging"
    }

    /** Crop rectangle + geometry. All fractions are 0..1 relative to the source frame. */
    data class Crop(
        val xFraction: Float = 0f,
        val yFraction: Float = 0f,
        val widthFraction: Float = 1f,
        val heightFraction: Float = 1f,
        val aspect: AspectRatio = AspectRatio.FREE,
        val rotationDegrees: Int = 0,
        val flipHorizontal: Boolean = false,
        val flipVertical: Boolean = false,
        val targetWidth: Int? = null,
        val targetHeight: Int? = null,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.CROP
        override val operationLabel: String get() = "Reframing"
        val isIdentity: Boolean
            get() = xFraction == 0f && yFraction == 0f &&
                widthFraction == 1f && heightFraction == 1f &&
                rotationDegrees % 360 == 0 && !flipHorizontal && !flipVertical &&
                targetWidth == null && targetHeight == null
    }

    data class Speed(
        val speed: Float = 1f,
        val reverse: Boolean = false,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.SPEED
        override val operationLabel: String get() = if (reverse) "Reversing" else "Changing speed"
    }

    data class FrameRate(
        val fps: Int = 30,
        val brightness: Float = 0f,
        val contrast: Float = 1f,
        val saturation: Float = 1f,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.FRAME_RATE
        override val operationLabel: String get() = "Adjusting frame rate"
        val hasColorAdjustment: Boolean
            get() = brightness != 0f || contrast != 1f || saturation != 1f
    }

    // ---------------------------------------------------------------- audio, text & privacy

    data class Audio(
        val mode: AudioMode = AudioMode.EXTRACT,
        val format: AudioFormat = AudioFormat.M4A,
        val volume: Float = 1f,
        val mute: Boolean = false,
        val musicUri: android.net.Uri? = null,
        val musicVolume: Float = 0.5f,
        val musicOffsetMs: Long = 0,
        val replaceOriginalAudio: Boolean = false,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.AUDIO
        override val operationLabel: String
            get() = when (mode) {
                AudioMode.EXTRACT -> "Extracting audio"
                AudioMode.REPLACE_MUSIC -> "Mixing background music"
                AudioMode.VOLUME -> "Adjusting volume"
                AudioMode.MUTE -> "Muting"
            }
    }

    data class TextOverlay(
        val text: String,
        val textFraction: Float = 0.07f,
        val colorArgb: Int = 0xFFFFFFFF.toInt(),
        val backgroundArgb: Int = 0x66000000,
        val xFraction: Float = 0.5f,
        val yFraction: Float = 0.85f,
        val startMs: Long = 0,
        val endMs: Long = -1,
        val bold: Boolean = true,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.TEXT_WATERMARK
        override val operationLabel: String get() = "Burning text"
    }

    data class ImageWatermark(
        val imageUri: android.net.Uri,
        val sizeFraction: Float = 0.2f,
        val xFraction: Float = 0.85f,
        val yFraction: Float = 0.1f,
        val opacity: Float = 0.85f,
        val startMs: Long = 0,
        val endMs: Long = -1,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.TEXT_WATERMARK
        override val operationLabel: String get() = "Applying watermark"
    }

    data class Blur(
        val xFraction: Float = 0.3f,
        val yFraction: Float = 0.3f,
        val widthFraction: Float = 0.3f,
        val heightFraction: Float = 0.3f,
        val style: BlurStyle = BlurStyle.BLUR,
        val strength: Int = 15,
        val startMs: Long = 0,
        val endMs: Long = -1,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.BLUR
        override val operationLabel: String get() = "Masking area"
    }

    data class Subtitles(
        val mode: SubtitleMode = SubtitleMode.BURN_IN,
        val subtitleUri: android.net.Uri? = null,
        val language: String = "und",
        val fontSizeFraction: Float = 0.05f,
        val bottomMarginFraction: Float = 0.08f,
        val style: SubtitleStyle = SubtitleStyle.WHITESHEEN,
    ) : ProcessingSpec {
        override val toolId: String get() = ToolId.SUBTITLES
        override val operationLabel: String
            get() = when (mode) {
                SubtitleMode.BURN_IN -> "Burning subtitles"
                SubtitleMode.ATTACH -> "Attaching subtitle track"
                SubtitleMode.EXTRACT -> "Extracting subtitles"
            }
    }
}

// --------------------------------------------------------------------------- value objects

enum class Container(
    val extension: String,
    val mime: String,
    val label: String,
    val supportsHardwareEncode: Boolean = true,
) {
    MP4("mp4", "video/mp4", "MP4"),
    MOV("mov", "video/quicktime", "MOV"),
    WEBM("webm", "video/webm", "WebM", supportsHardwareEncode = false),
    MKV("mkv", "video/x-matroska", "MKV", supportsHardwareEncode = false),
    AVI("avi", "video/x-msvideo", "AVI", supportsHardwareEncode = false),
    GIF("gif", "image/gif", "GIF"),
}

enum class VideoCodec(val label: String, val ffmpegName: String) {
    H264("H.264", "libx264"),
    H265("H.265 / HEVC", "libx265"),
    VP9("VP9", "libvpx-vp9"),
    AV1("AV1", "libaom-av1"),
    COPY("Copy (no re-encode)", "copy"),
}

enum class AudioCodec(val label: String, val ffmpegName: String) {
    AAC("AAC", "aac"),
    OPUS("Opus", "libopus"),
    MP3("MP3", "libmp3lame"),
    NONE("No audio", "none"),
    COPY("Copy (no re-encode)", "copy"),
}

/** Ordered from smallest to largest output. */
enum class QualityPreset(
    val label: String,
    val crf: Int,
    val maxWidth: Int,
    val audioKbps: Int,
    val description: String,
) {
    SMALL("Small · 480p", 30, 854, 64, "Smallest file, good for sharing"),
    BALANCED("Balanced · 720p", 25, 1280, 96, "Recommended quality / size mix"),
    HIGH("Good · 1080p", 21, 1920, 128, "Near original quality"),
    SOURCE("Keep source quality", 18, 0, 160, "Only re-encode what is needed"),
}

enum class SplitMode(val label: String) {
    EQUAL_PARTS("Equal parts"),
    CUSTOM_TIMESTAMPS("Custom timestamps"),
    FIXED_DURATION("Fixed duration"),
}

enum class AspectRatio(val w: Int, val h: Int, val label: String) {
    FREE(0, 0, "Free"),
    R_16_9(16, 9, "16:9"),
    R_9_16(9, 16, "9:16"),
    R_1_1(1, 1, "1:1"),
    R_4_5(4, 5, "4:5"),
    R_4_3(4, 3, "4:3"),
    R_3_4(3, 4, "3:4"),
    R_21_9(21, 9, "21:9");

    /**
     * Centered crop (fractions of the source frame) that keeps as much of the picture as
     * possible while matching this aspect ratio.
     */
    fun fitFraction(frameWidth: Int, frameHeight: Int): CropRectF {
        if (this == FREE || frameWidth <= 0 || frameHeight <= 0) return CropRectF(0f, 0f, 1f, 1f)
        val target = w.toDouble() / h
        val frame = frameWidth.toDouble() / frameHeight
        return if (frame > target) {
            // Source is too wide -> crop horizontally.
            val fraction = (target / frame).toFloat()
            CropRectF(x = (1f - fraction) / 2f, y = 0f, width = fraction, height = 1f)
        } else {
            // Source is too tall -> crop vertically.
            val fraction = (frame / target).toFloat()
            CropRectF(x = 0f, y = (1f - fraction) / 2f, width = 1f, height = fraction)
        }
    }
}

/** Normalized (0..1) rectangle inside the source frame. */
data class CropRectF(val x: Float, val y: Float, val width: Float, val height: Float) {
    val isValid: Boolean
        get() = width > 0f && height > 0f &&
            x in 0f..1f && y in 0f..1f &&
            x + width <= 1.0001f && y + height <= 1.0001f
}

enum class AudioMode(val label: String) {
    EXTRACT("Extract audio"),
    REPLACE_MUSIC("Add background music"),
    VOLUME("Adjust volume"),
    MUTE("Mute"),
}

enum class AudioFormat(val extension: String, val mime: String, val label: String) {
    MP3("mp3", "audio/mpeg", "MP3"),
    M4A("m4a", "audio/mp4", "M4A"),
    WAV("wav", "audio/wav", "WAV"),
    OPUS("opus", "audio/opus", "Opus"),
}

enum class BlurStyle(val label: String) {
    BLUR("Blur"),
    PIXELATE("Pixelate (mosaic)"),
}

enum class SubtitleMode(val label: String) {
    BURN_IN("Burn into video"),
    ATTACH("Add as a track"),
    EXTRACT("Extract to file"),
}

enum class SubtitleStyle(val label: String) {
    WHITE("White"),
    WHITESHEEN("White with shadow"),
    YELLOW("Yellow"),
    BOXED("Boxed"),
}

/** Convenience helper so the UI can show a spec without a `when` in every composable. */
fun ProcessingSpec.describe(): String = when (this) {
    is ProcessingSpec.Trim -> "Keep ${FormatUtils.formatDurationPrecise(startMs)} → " +
        FormatUtils.formatDurationPrecise(endMs)
    is ProcessingSpec.Split -> when (mode) {
        SplitMode.EQUAL_PARTS -> "$parts equal parts"
        SplitMode.CUSTOM_TIMESTAMPS -> "${timestampsMs.size + 1} clips"
        SplitMode.FIXED_DURATION -> "Fixed duration"
    }
    is ProcessingSpec.Merge -> "Combine clips"
    is ProcessingSpec.Compress -> if (targetBytes != null) {
        "Target ${FormatUtils.formatBytes(targetBytes)}"
    } else preset.label
    is ProcessingSpec.Convert -> "${container.label} · ${videoCodec.label}"
    is ProcessingSpec.Remux -> "Fast remux to ${container.label}"
    is ProcessingSpec.VideoToGif -> "${fps} fps · ${width}px wide"
    is ProcessingSpec.GifToVideo -> "GIF → ${container.label}"
    is ProcessingSpec.Slideshow -> "1 image every ${frameDurationMs / 1000.0}s"
    is ProcessingSpec.Crop -> if (aspect == AspectRatio.FREE) "Free crop" else aspect.label
    is ProcessingSpec.Speed -> when {
        reverse -> "Reverse"
        speed != 1f -> FormatUtils.formatSpeed(speed) + " speed"
        else -> "Normal speed"
    }
    is ProcessingSpec.FrameRate -> "$fps fps"
    is ProcessingSpec.Audio -> operationLabel
    is ProcessingSpec.TextOverlay -> "“$text”"
    is ProcessingSpec.ImageWatermark -> "Image watermark"
    is ProcessingSpec.Blur -> "${style.label} mask"
    is ProcessingSpec.Subtitles -> operationLabel
}

/** Marks specs that can be applied to many videos with the same settings. */
val ProcessingSpec.isBatchFriendly: Boolean
    get() = this is ProcessingSpec.Convert ||
        this is ProcessingSpec.Compress ||
        this is ProcessingSpec.Remux
