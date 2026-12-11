package com.example.toolbox.domain.usecase

import com.example.toolbox.domain.model.Tool
import com.example.toolbox.domain.model.ToolCategory
import com.example.toolbox.domain.model.ToolEngine
import com.example.toolbox.domain.model.ToolIcon
import com.example.toolbox.domain.model.ToolId

/**
 * Single source of truth for the tool hub. Pure Kotlin so it can be unit tested and filtered
 * from any layer (home grid, search, share-sheet tool chooser, ...).
 */
object ToolCatalog {

    val all: List<Tool> = listOf(
        // ------------------------------------------------------------------ convert & compress
        Tool(
            id = ToolId.COMPRESS,
            title = "Video Compressor",
            description = "Shrink a video by targeting a file size or a quality preset, " +
                "with an estimated output size before you start.",
            category = ToolCategory.CONVERT,
            icon = ToolIcon.COMPRESS,
            engine = ToolEngine.HYBRID,
            keywords = listOf("small", "reduce", "size", "mb", "bitrate", "crf", "quality"),
        ),
        Tool(
            id = ToolId.CONVERT,
            title = "Format Converter",
            description = "Convert between MP4, MOV, WebM, MKV and AVI and pick the codec.",
            category = ToolCategory.CONVERT,
            icon = ToolIcon.CONVERT,
            engine = ToolEngine.HYBRID,
            keywords = listOf("mp4", "mov", "webm", "mkv", "avi", "codec", "h264", "h265", "vp9"),
        ),
        Tool(
            id = ToolId.BATCH,
            title = "Batch Transcoder",
            description = "Queue many videos with one shared setting and track each item " +
                "with retry on failure.",
            category = ToolCategory.CONVERT,
            icon = ToolIcon.BATCH,
            engine = ToolEngine.FFMPEG,
            multiInput = true,
            keywords = listOf("queue", "bulk", "multiple", "convert many", "list"),
        ),
        Tool(
            id = ToolId.REMUX,
            title = "Lossless Remux",
            description = "Move video into another container without re-encoding - instant " +
                "and 100% lossless when the codecs allow it.",
            category = ToolCategory.CONVERT,
            icon = ToolIcon.REMUX,
            engine = ToolEngine.FFMPEG,
            keywords = listOf("stream copy", "no re-encode", "fast", "container", "mkv to mp4"),
        ),
        Tool(
            id = ToolId.VIDEO_TO_GIF,
            title = "Video → GIF",
            description = "Turn a clip into an animated GIF with adjustable FPS, width " +
                "and colour palette.",
            category = ToolCategory.CONVERT,
            icon = ToolIcon.GIF,
            engine = ToolEngine.FFMPEG,
            keywords = listOf("gif", "animation", "sticker", "meme"),
        ),
        Tool(
            id = ToolId.GIF_TO_VIDEO,
            title = "GIF → Video",
            description = "Convert an animated GIF into a smooth MP4 you can share anywhere.",
            category = ToolCategory.CONVERT,
            icon = ToolIcon.GIF_TO_VIDEO,
            engine = ToolEngine.FFMPEG,
            keywords = listOf("gif", "mp4", "convert", "upload"),
        ),
        Tool(
            id = ToolId.SLIDESHOW,
            title = "Slideshow Maker",
            description = "Combine photos into an MP4 or GIF slideshow with a custom frame " +
                "duration.",
            category = ToolCategory.CONVERT,
            icon = ToolIcon.SLIDESHOW,
            engine = ToolEngine.FFMPEG,
            multiInput = true,
            acceptsPhotos = true,
            keywords = listOf("photos", "images", "pictures", "album", "ppt", "story"),
        ),

        // ------------------------------------------------------------------ edit & transform
        Tool(
            id = ToolId.TRIM,
            title = "Video Trimmer",
            description = "Cut the start or end with a visual timeline, 0.1 s precision and " +
                "an exact timestamp field.",
            category = ToolCategory.EDIT,
            icon = ToolIcon.TRIM,
            engine = ToolEngine.MEDIA3,
            keywords = listOf("cut", "crop start", "shorten", "length", "slice"),
        ),
        Tool(
            id = ToolId.SPLIT,
            title = "Video Splitter",
            description = "Split by equal segments or custom timestamps and save each part.",
            category = ToolCategory.EDIT,
            icon = ToolIcon.SPLIT,
            engine = ToolEngine.FFMPEG,
            keywords = listOf("divide", "segments", "parts", "chapters", "reels"),
        ),
        Tool(
            id = ToolId.MERGE,
            title = "Video Merger",
            description = "Reorder and join several clips into one continuous video.",
            category = ToolCategory.EDIT,
            icon = ToolIcon.MERGE,
            engine = ToolEngine.MEDIA3,
            multiInput = true,
            keywords = listOf("join", "combine", "concat", "stitch", "join videos"),
        ),
        Tool(
            id = ToolId.CROP,
            title = "Crop, Resize, Rotate & Flip",
            description = "Aspect ratio presets, free crop, resolution scaling, rotation and " +
                "mirroring.",
            category = ToolCategory.EDIT,
            icon = ToolIcon.CROP,
            engine = ToolEngine.MEDIA3,
            keywords = listOf("aspect", "16:9", "9:16", "portrait", "landscape", "mirror"),
        ),
        Tool(
            id = ToolId.SPEED,
            title = "Speed & Reverse",
            description = "Playback speed from 0.25x to 4x plus true reverse playback.",
            category = ToolCategory.EDIT,
            icon = ToolIcon.SPEED,
            engine = ToolEngine.HYBRID,
            keywords = listOf("slow motion", "timelapse", "fast", "backwards", "reverse"),
        ),
        Tool(
            id = ToolId.FRAME_RATE,
            title = "Frame Rate & Colour",
            description = "Change FPS (24/30/60 or custom) and tune brightness, contrast and " +
                "saturation.",
            category = ToolCategory.EDIT,
            icon = ToolIcon.FRAME_RATE,
            engine = ToolEngine.FFMPEG,
            keywords = listOf("fps", "60fps", "24fps", "brightness", "contrast", "saturation"),
        ),

        // ------------------------------------------------------------------ audio, text, privacy
        Tool(
            id = ToolId.AUDIO,
            title = "Audio Tools",
            description = "Extract audio as MP3/M4A/WAV/Opus, add background music, change " +
                "volume or mute the track.",
            category = ToolCategory.PRIVACY,
            icon = ToolIcon.AUDIO,
            engine = ToolEngine.HYBRID,
            keywords = listOf("music", "mute", "volume", "mp3", "sound", "song", "audio only"),
        ),
        Tool(
            id = ToolId.TEXT_WATERMARK,
            title = "Text & Watermark",
            description = "Burn in a caption or place an image/logo watermark with position " +
                "and timing controls.",
            category = ToolCategory.PRIVACY,
            icon = ToolIcon.TEXT,
            engine = ToolEngine.FFMPEG,
            keywords = listOf("caption", "logo", "brand", "title", "text", "stamp"),
        ),
        Tool(
            id = ToolId.BLUR,
            title = "Blur / Mask Area",
            description = "Blur or pixelate a face, number plate, logo or hardcoded subtitle.",
            category = ToolCategory.PRIVACY,
            icon = ToolIcon.BLUR,
            engine = ToolEngine.FFMPEG,
            keywords = listOf("redact", "censor", "mosaic", "hide", "face", "privacy"),
        ),
        Tool(
            id = ToolId.SUBTITLES,
            title = "Subtitles",
            description = "Attach SRT/VTT captions, burn them into the picture or extract " +
                "the subtitle track.",
            category = ToolCategory.PRIVACY,
            icon = ToolIcon.SUBTITLES,
            engine = ToolEngine.FFMPEG,
            keywords = listOf("srt", "vtt", "caption", "hardsub", "softsub", "translate"),
        ),

        // ------------------------------------------------------------------ developer tools (5 tools)
        Tool(
            id = ToolId.JSON_FORMATTER,
            title = "JSON Formatter",
            description = "Pretty-print/format valid JSON with clear syntax error messages and line/position hints for invalid JSON.",
            category = ToolCategory.DEV,
            icon = ToolIcon.TEXT,
            engine = ToolEngine.HYBRID,
            keywords = listOf("json", "pretty print", "format", "syntax", "lint"),
        ),
        Tool(
            id = ToolId.BASE64,
            title = "Base64 Encoder & Decoder",
            description = "UTF-8 safe Base64 encoding and decoding with validation errors on malformed input.",
            category = ToolCategory.DEV,
            icon = ToolIcon.TEXT,
            engine = ToolEngine.HYBRID,
            keywords = listOf("base64", "encode", "decode", "utf-8"),
        ),
        Tool(
            id = ToolId.URL_CODEC,
            title = "URL Encoder & Decoder",
            description = "Encode strings to URL-safe format and decode URL-encoded strings.",
            category = ToolCategory.DEV,
            icon = ToolIcon.TEXT,
            engine = ToolEngine.HYBRID,
            keywords = listOf("url", "encode", "decode", "percent encoding"),
        ),
        Tool(
            id = ToolId.REGEX_TESTER,
            title = "Regex Tester / Utility",
            description = "Test regular expressions against sample text with match highlighting/extraction.",
            category = ToolCategory.DEV,
            icon = ToolIcon.TEXT,
            engine = ToolEngine.HYBRID,
            keywords = listOf("regex", "regular expression", "match", "pattern", "test"),
        ),
        Tool(
            id = ToolId.DATA_FORMATTER,
            title = "Code / Data Formatter",
            description = "Format or clean structured text/data snippets.",
            category = ToolCategory.DEV,
            icon = ToolIcon.TEXT,
            engine = ToolEngine.HYBRID,
            keywords = listOf("data", "formatter", "snippet", "clean", "code"),
        ),
    )

    private val index: Map<String, Tool> = all.associateBy { it.id }

    fun byId(id: String): Tool? = index[id]

    fun requireById(id: String): Tool = index[id]
        ?: throw IllegalArgumentException("Unknown tool id: $id")

    fun inCategory(category: ToolCategory): List<Tool> = all.filter { it.category == category }

    fun categories(): List<ToolCategory> = ToolCategory.entries

    /**
     * Case-insensitive match over title, description and keywords. An empty query returns
     * everything so the hub can double as a plain browser.
     */
    fun search(query: String, category: ToolCategory? = null): List<Tool> {
        val pool = if (category == null) all else inCategory(category)
        val needle = query.trim()
        if (needle.isEmpty()) return pool
        val tokens = needle.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        return pool.filter { tool ->
            val haystack = buildString {
                append(tool.title.lowercase())
                append(' ')
                append(tool.description.lowercase())
                append(' ')
                append(tool.keywords.joinToString(" ").lowercase())
                append(' ')
                append(tool.id.replace('_', ' ').lowercase())
            }
            tokens.all { token -> haystack.contains(token) }
        }
    }

    fun isMultiInput(toolId: String): Boolean = byId(toolId)?.multiInput == true
    fun acceptsPhotos(toolId: String): Boolean = byId(toolId)?.acceptsPhotos == true
}
