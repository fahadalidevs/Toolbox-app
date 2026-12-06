package com.example.toolbox.data.engine.ffmpeg

import com.example.toolbox.domain.model.AudioFormat
import com.example.toolbox.domain.model.Container
import com.example.toolbox.domain.model.ProcessingSpec
import com.example.toolbox.domain.model.SplitMode
import com.example.toolbox.domain.model.SubtitleMode
import com.example.toolbox.domain.usecase.SourceStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every FFmpeg command is a pure function of its spec, so the argument lists can be asserted
 * without a device: these tests are the contract for what actually runs on the phone.
 */
class FFmpegCommandsTest {

    private val input = File("/tmp/in.mp4")
    private val output = File("/tmp/out.mp4")

    // ------------------------------------------------------------------------------ trim

    @Test
    fun `trim seeks before the input and keeps the requested window`() {
        val command = FFmpegCommands.trim(input, output, startMs = 1_500, endMs = 4_000)

        assertEquals("1.500", command.args[command.args.indexOf("-ss") + 1])
        assertEquals("2.500", command.args[command.args.indexOf("-t") + 1])
        assertEquals(input.path, command.args[command.args.indexOf("-i") + 1])
        assertEquals(output.path, command.args.last())
        assertEquals(2_500L, command.durationMs)
        assertTrue(command.args.contains("libx264"))
    }

    @Test
    fun `trim never asks for a shorter than 100ms window`() {
        val command = FFmpegCommands.trim(input, output, startMs = 1_000, endMs = 1_010)
        assertEquals(100L, command.durationMs)
        assertEquals("0.100", command.args[command.args.indexOf("-t") + 1])
    }

    // ------------------------------------------------------------------------- atempo chain

    @Test
    fun `atempo chains stay inside the supported 0_5 to 2 range`() {
        assertEquals("atempo=2.000,atempo=2.000", FFmpegCommands.atempoChain(4f))
        assertEquals("atempo=2.000,atempo=1.500", FFmpegCommands.atempoChain(3f))
        assertEquals("atempo=0.500,atempo=0.500", FFmpegCommands.atempoChain(0.25f))
        assertEquals("atempo=1.500", FFmpegCommands.atempoChain(1.5f))
    }

    @Test
    fun `atempo chain parts all stay within the ffmpeg limits`() {
        listOf(0.25f, 0.4f, 1f, 1.7f, 3.3f, 7.5f).forEach { speed ->
            FFmpegCommands.atempoChain(speed)
                .removePrefix("atempo=")
                .split(',')
                .map { it.removePrefix("atempo=").toFloat() }
                .forEach { factor ->
                    assertTrue("factor $factor out of range for $speed", factor in 0.5f..2.0f)
                }
        }
    }

    // ----------------------------------------------------------------------------- split

    @Test
    fun `equal parts split covers the whole clip exactly once`() {
        val ranges = FFmpegCommands.splitRanges(
            ProcessingSpec.Split(mode = SplitMode.EQUAL_PARTS, parts = 4),
            durationMs = 10_000,
        )

        assertEquals(4, ranges.size)
        assertEquals(0L to 2_500L, ranges[0])
        assertEquals(7_500L to 10_000L, ranges.last())
        assertEquals(0L, ranges.first().first)
        assertEquals(10_000L, ranges.last().second)
        ranges.zipWithNext().forEach { (a, b) -> assertEquals(a.second, b.first) }
    }

    @Test
    fun `custom timestamps are sorted and clipped to the clip`() {
        val ranges = FFmpegCommands.splitRanges(
            ProcessingSpec.Split(
                mode = SplitMode.CUSTOM_TIMESTAMPS,
                timestampsMs = listOf(9_000L, 3_000L, 99_999L),
            ),
            durationMs = 10_000,
        )
        assertEquals(listOf(0L, 3_000L, 9_000L, 10_000L), ranges.flatMap { listOf(it.first, it.second) }.distinct())
    }

    @Test
    fun `fixed duration split produces as many parts as fit`() {
        val ranges = FFmpegCommands.splitRanges(
            ProcessingSpec.Split(
                mode = SplitMode.FIXED_DURATION,
                timestampsMs = listOf(4_000L),
            ),
            durationMs = 10_000,
        )
        assertEquals(3, ranges.size)
        assertEquals(8_000L to 10_000L, ranges.last())
    }

    @Test
    fun `split of a zero length clip is empty`() {
        assertTrue(
            FFmpegCommands.splitRanges(
                ProcessingSpec.Split(mode = SplitMode.EQUAL_PARTS, parts = 2),
                durationMs = 0,
            ).isEmpty(),
        )
    }

    // ------------------------------------------------------------------------------ GIF

    @Test
    fun `gif output maps the palette stream and never the audio track`() {
        val command = FFmpegCommands.videoToGif(
            input, output, ProcessingSpec.VideoToGif(fps = 12, width = 320), durationMs = 5_000,
        )
        val mapIndex = command.args.indexOf("-map")
        assertTrue(mapIndex >= 0)
        assertEquals("[v]", command.args[mapIndex + 1])
        assertFalse(command.args.contains("0:a?"))
        assertTrue(command.args.any { it.startsWith("fps=12") })
    }

    @Test
    fun `gif loop flag toggles between infinite and single pass`() {
        val loop = FFmpegCommands.videoToGif(
            input, output, ProcessingSpec.VideoToGif(loop = true), durationMs = 1_000,
        )
        val noLoop = FFmpegCommands.videoToGif(
            input, output, ProcessingSpec.VideoToGif(loop = false), durationMs = 1_000,
        )
        assertEquals("0", loop.args[loop.args.indexOf("-loop") + 1])
        assertEquals("-1", noLoop.args[noLoop.args.indexOf("-loop") + 1])
    }

    // ------------------------------------------------------------------------- compression

    @Test
    fun `target size compression converts bytes into a kbps ceiling`() {
        // 10 seconds, 5 MB target, 96 kbps audio -> (5_000_000 * 8 / 10) / 1000 - 96 = 3904
        val kbps = FFmpegCommands.targetBitrateKbps(
            targetBytes = 5_000_000, durationMs = 10_000, audioKbps = 96, hasAudio = true,
        )
        assertEquals(3_904, kbps)
    }

    @Test
    fun `target bitrate never drops below a watchable floor`() {
        assertEquals(
            100,
            FFmpegCommands.targetBitrateKbps(1_000, 600_000, 128, hasAudio = true),
        )
        assertEquals(
            1_500,
            FFmpegCommands.targetBitrateKbps(1_000, 0, 128, hasAudio = true),
        )
    }

    @Test
    fun `compression with a target size pins the video bitrate`() {
        val stats = SourceStats(
            sizeBytes = 50_000_000, durationMs = 30_000, width = 1920, height = 1080,
            frameRate = 30f,
        )
        val command = FFmpegCommands.compress(
            input, output,
            ProcessingSpec.Compress(targetBytes = 10_000_000),
            stats,
        )
        val bitrateIndex = command.args.indexOf("-b:v")
        assertTrue(bitrateIndex >= 0)
        assertTrue(command.args[bitrateIndex + 1].endsWith("k"))
        assertTrue(command.args.contains("-maxrate"))
    }

    @Test
    fun `source quality preset does not downscale a 720p video`() {
        val stats = SourceStats(
            sizeBytes = 20_000_000, durationMs = 30_000, width = 1280, height = 720,
            frameRate = 30f,
        )
        val command = FFmpegCommands.compress(
            input, output, ProcessingSpec.Compress(), stats,
        )
        assertFalse(command.args.contains("-vf"))
    }

    @Test
    fun `downscaling kicks in when the source is wider than the preset`() {
        val stats = SourceStats(
            sizeBytes = 200_000_000, durationMs = 60_000, width = 3840, height = 2160,
            frameRate = 30f,
        )
        val command = FFmpegCommands.compress(
            input, output, ProcessingSpec.Compress(), stats,
        )
        val vfIndex = command.args.indexOf("-vf")
        assertTrue(vfIndex >= 0)
        assertTrue(command.args[vfIndex + 1].contains("scale=1280:-2"))
    }

    // -------------------------------------------------------------------------- containers

    @Test
    fun `remux is a pure stream copy`() {
        val command = FFmpegCommands.remux(input, output, Container.MKV, durationMs = 1_000)
        assertTrue(command.args.contains("copy"))
        assertTrue(command.args.contains("0:a?"))
        assertEquals("matroska", command.args[command.args.indexOf("-f") + 1])
    }

    @Test
    fun `even dimensions are always safe for yuv420p encoders`() {
        assertEquals(1920, FFmpegCommands.even(1921))
        assertEquals(1078, FFmpegCommands.even(1079))
        assertEquals(2, FFmpegCommands.even(1))
        assertEquals(2, FFmpegCommands.even(-5))
    }

    @Test
    fun `faststart is enabled for every mp4 output`() {
        val args = FFmpegCommands.formatArgs(Container.MP4)
        assertTrue(args.contains("+faststart"))
        assertFalse(FFmpegCommands.formatArgs(Container.MOV).contains("+faststart"))
    }

    // ----------------------------------------------------------------------------- audio

    @Test
    fun `audio extraction writes the right codec and extension`() {
        val mp3 = FFmpegCommands.extractAudio(
            input, File("/tmp/a.mp3"), AudioFormat.MP3, durationMs = 3_000,
        )
        assertTrue(mp3.args.contains("libmp3lame"))
        assertTrue(mp3.args.contains("-vn"))
        assertTrue(mp3.args.last().endsWith("a.mp3"))

        val wav = FFmpegCommands.extractAudio(
            input, File("/tmp/a.wav"), AudioFormat.WAV, durationMs = 3_000,
        )
        assertTrue(wav.args.contains("pcm_s16le"))
    }

    @Test
    fun `mute copies the video stream untouched`() {
        val command = FFmpegCommands.mute(input, output, durationMs = 1_000)
        assertTrue(command.args.contains("-an"))
        assertTrue(command.args.contains("copy"))
    }

    // ------------------------------------------------------------------------- mime / names

    @Test
    fun `mime types match what MediaStore expects`() {
        assertEquals("image/gif", FFmpegCommands.outputMimeType(ProcessingSpec.VideoToGif()))
        assertEquals(
            "video/mp4",
            FFmpegCommands.outputMimeType(ProcessingSpec.Slideshow()),
        )
        assertEquals(
            "image/gif",
            FFmpegCommands.outputMimeType(ProcessingSpec.Slideshow(outputGif = true)),
        )
        assertEquals(
            "text/x-srt",
            FFmpegCommands.outputMimeType(ProcessingSpec.Subtitles(mode = SubtitleMode.EXTRACT)),
        )
        assertEquals(
            "video/mp4",
            FFmpegCommands.outputMimeType(ProcessingSpec.Subtitles(mode = SubtitleMode.ATTACH)),
        )
        assertEquals("audio/mp4", FFmpegCommands.outputMimeType(ProcessingSpec.Audio()))
        assertEquals(
            "audio/mpeg",
            FFmpegCommands.outputMimeType(ProcessingSpec.Audio(format = AudioFormat.MP3)),
        )
        assertEquals("video/webm", FFmpegCommands.outputMimeType(ProcessingSpec.Remux(Container.WEBM)))
    }

    @Test
    fun `default extensions follow the tool`() {
        assertEquals("gif", FFmpegCommands.defaultExtension(ProcessingSpec.VideoToGif()))
        assertEquals("srt", FFmpegCommands.defaultExtension(ProcessingSpec.Subtitles(SubtitleMode.EXTRACT)))
        assertEquals("mp3", FFmpegCommands.defaultExtension(ProcessingSpec.Audio(format = AudioFormat.MP3)))
        assertEquals("mkv", FFmpegCommands.defaultExtension(ProcessingSpec.Remux(Container.MKV)))
        assertEquals("mp4", FFmpegCommands.defaultExtension(ProcessingSpec.Trim(0, 1_000)))
    }

    // ------------------------------------------------------------------------- timing gates

    @Test
    fun `enable expression is omitted for whole clip overlays`() {
        assertNull(FFmpegCommands.enableExpression(0, -1, 10_000))
        assertEquals(
            "between(t,2.000,5.000)",
            FFmpegCommands.enableExpression(2_000, 5_000, 10_000),
        )
        // end before start is meaningless -> no gate
        assertNull(FFmpegCommands.enableExpression(5_000, 4_000, 10_000))
    }

    @Test
    fun `concat list escapes quotes in file paths`() {
        val dir = createTempDir(prefix = "cmd")
        try {
            val file = File(dir, "list.txt")
            val clip = File(dir, "it's a clip.mp4")
            FFmpegCommands.writeConcatList(file, listOf(clip))
            val text = file.readText()
            assertTrue(text.contains("a clip.mp4"))
            assertTrue(text.contains("'\\''"))
            assertTrue(text.startsWith("file '"))
            assertTrue(text.trim().endsWith("'"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
