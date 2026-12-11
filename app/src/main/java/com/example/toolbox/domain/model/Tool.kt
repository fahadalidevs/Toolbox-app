package com.example.toolbox.domain.model

/** Stable identifiers used in navigation routes, jobs and deep links. */
object ToolId {
    // Convert & Compress
    const val COMPRESS = "compress"
    const val CONVERT = "convert"
    const val BATCH = "batch"
    const val REMUX = "remux"
    const val VIDEO_TO_GIF = "video_to_gif"
    const val GIF_TO_VIDEO = "gif_to_video"
    const val SLIDESHOW = "slideshow"

    // Edit & Transform
    const val TRIM = "trim"
    const val SPLIT = "split"
    const val MERGE = "merge"
    const val CROP = "crop"
    const val SPEED = "speed"
    const val FRAME_RATE = "frame_rate"

    // Audio, Text & Privacy
    const val AUDIO = "audio"
    const val TEXT_WATERMARK = "text_watermark"
    const val BLUR = "blur"
    const val SUBTITLES = "subtitles"

    // Developer Tools (5 tools)
    const val JSON_FORMATTER = "json_formatter"
    const val BASE64 = "base64_codec"
    const val URL_CODEC = "url_codec"
    const val REGEX_TESTER = "regex_tester"
    const val DATA_FORMATTER = "data_formatter"
}

/** Which engine executes a tool - shown to the user as a small badge. */
enum class ToolEngine(val label: String) {
    /** Media3 `Transformer`, hardware (MediaCodec) accelerated. */
    MEDIA3("Hardware"),

    /** Bundled FFmpeg, software but far more capable. */
    FFMPEG("FFmpeg"),

    /** Media3 first, FFmpeg fallback for exotic containers/codecs. */
    HYBRID("Hardware + FFmpeg"),
}

enum class ToolCategory(val title: String, val subtitle: String) {
    CONVERT("Convert & Compress", "Change format, quality, size and container"),
    EDIT("Edit & Transform", "Trim, merge, crop, retime and colour your clips"),
    PRIVACY("Audio, Text & Privacy", "Soundtracks, captions, watermarks and masking"),
    DEV("Developer Tools", "JSON, Base64, URL, Regex and Data formatting utilities"),
}

/** The catalog is engine agnostic - the UI maps this to an [androidx.compose.ui.graphics.vector.ImageVector]. */
enum class ToolIcon {
    COMPRESS,
    CONVERT,
    BATCH,
    REMUX,
    GIF,
    GIF_TO_VIDEO,
    SLIDESHOW,
    TRIM,
    SPLIT,
    MERGE,
    CROP,
    SPEED,
    FRAME_RATE,
    AUDIO,
    TEXT,
    BLUR,
    SUBTITLES,
}

data class Tool(
    val id: String,
    val title: String,
    val description: String,
    val category: ToolCategory,
    val icon: ToolIcon,
    val engine: ToolEngine,
    /** True when the tool takes several videos (merge / slideshow). */
    val multiInput: Boolean = false,
    /** True when photos (not videos) are valid input. */
    val acceptsPhotos: Boolean = false,
    /** Extra words the tool hub search matches on. */
    val keywords: List<String> = emptyList(),
)
