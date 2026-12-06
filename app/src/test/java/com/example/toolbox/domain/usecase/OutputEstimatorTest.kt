package com.example.toolbox.domain.usecase

import com.example.toolbox.domain.model.AudioCodec
import com.example.toolbox.domain.model.Container
import com.example.toolbox.domain.model.ProcessingSpec
import com.example.toolbox.domain.model.QualityPreset
import com.example.toolbox.domain.model.VideoCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputEstimatorTest {

    private val source = SourceStats(
        sizeBytes = 100_000_000,
        durationMs = 60_000,
        width = 1920,
        height = 1080,
        frameRate = 30f,
        hasAudio = true,
        audioBitrateKbps = 128,
    )

    @Test
    fun `source statistics helpers expose seconds and bitrate`() {
        assertEquals(60f, source.seconds)
        assertEquals(1920L * 1080L, source.pixels)
        // 100 MB in 60 s ≈ 13 333 kbps
        assertEquals(13_333L, source.averageBitrateKbps)
    }

    // -------------------------------------------------------------------------- compression

    @Test
    fun `target size estimate is treated as exact`() {
        val result = OutputEstimator.estimate(ProcessingSpec.Compress(targetBytes = 25_000_000), source)
        assertEquals(25_000_000L, result.sizeBytes)
        assertEquals(EstimateResult.Confidence.HIGH, result.confidence)
    }

    @Test
    fun `preset compression shrinks a large source`() {
        val result = OutputEstimator.estimate(
            ProcessingSpec.Compress(preset = QualityPreset.BALANCED),
            source,
        )
        assertTrue("expected smaller than source", result.sizeBytes < source.sizeBytes)
        assertTrue(result.sizeBytes > 0)
        assertTrue(result.note.contains("1280"))
    }

    @Test
    fun `source quality preset keeps close to the original bitrate`() {
        val small = OutputEstimator.estimate(ProcessingSpec.Compress(preset = QualityPreset.SMALL), source)
        val keep = OutputEstimator.estimate(ProcessingSpec.Compress(preset = QualityPreset.SOURCE), source)
        assertTrue(small.sizeBytes < keep.sizeBytes)
    }

    @Test
    fun `unknown source yields unknown estimate instead of a wrong promise`() {
        val result = OutputEstimator.estimate(ProcessingSpec.Compress(), null)
        assertEquals(0L, result.sizeBytes)
        assertEquals(EstimateResult.Confidence.APPROXIMATE, result.confidence)
    }

    // ---------------------------------------------------------------------------- convert

    @Test
    fun `stream copy is estimated as a copy of the source`() {
        val result = OutputEstimator.estimate(
            ProcessingSpec.Convert(videoCodec = VideoCodec.COPY, audioCodec = AudioCodec.COPY),
            source,
        )
        assertEquals(source.sizeBytes, result.sizeBytes)
        assertEquals(EstimateResult.Confidence.HIGH, result.confidence)
    }

    @Test
    fun `hevc output is estimated smaller than h264 output`() {
        val h264 = OutputEstimator.estimate(ProcessingSpec.Convert(), source)
        val h265 = OutputEstimator.estimate(ProcessingSpec.Convert(videoCodec = VideoCodec.H265), source)
        assertTrue(h265.sizeBytes < h264.sizeBytes)
    }

    @Test
    fun `downscaling reduces the estimate`() {
        val full = OutputEstimator.estimate(ProcessingSpec.Convert(), source)
        val half = OutputEstimator.estimate(
            ProcessingSpec.Convert(maxWidth = 960),
            source,
        )
        assertTrue(half.sizeBytes < full.sizeBytes)
    }

    // ------------------------------------------------------------------------ trim / speed

    @Test
    fun `trim estimate scales linearly with the kept range`() {
        val result = OutputEstimator.estimate(ProcessingSpec.Trim(0, 30_000), source)
        assertEquals(50_000_000L, result.sizeBytes)
        assertEquals(EstimateResult.Confidence.HIGH, result.confidence)
    }

    @Test
    fun `speeding up shortens the output`() {
        val fast = OutputEstimator.estimate(ProcessingSpec.Speed(speed = 2f), source)
        val slow = OutputEstimator.estimate(ProcessingSpec.Speed(speed = 0.5f), source)
        assertTrue(fast.sizeBytes < source.sizeBytes)
        assertTrue(slow.sizeBytes > source.sizeBytes)
    }

    @Test
    fun `reverse keeps the same amount of data`() {
        val result = OutputEstimator.estimate(ProcessingSpec.Speed(reverse = true), source)
        assertEquals(source.sizeBytes, result.sizeBytes)
    }

    // ------------------------------------------------------------------------------ audio

    @Test
    fun `audio estimate depends on the output format`() {
        val mp3 = OutputEstimator.estimate(
            ProcessingSpec.Audio(format = com.example.toolbox.domain.model.AudioFormat.MP3),
            source,
        )
        val wav = OutputEstimator.estimate(
            ProcessingSpec.Audio(format = com.example.toolbox.domain.model.AudioFormat.WAV),
            source,
        )
        // 192 kbps for 60 s
        assertEquals(192_000L * 60 / 8 * 1000 / 1000, mp3.sizeBytes)
        assertTrue(wav.sizeBytes > mp3.sizeBytes)
    }

    @Test
    fun `gif estimate grows with resolution and frame rate`() {
        val narrow = OutputEstimator.estimate(
            ProcessingSpec.VideoToGif(fps = 10, width = 240),
            source,
        )
        val wide = OutputEstimator.estimate(
            ProcessingSpec.VideoToGif(fps = 30, width = 720),
            source,
        )
        assertTrue(wide.sizeBytes > narrow.sizeBytes)
        assertTrue(narrow.sizeBytes > 0)
    }

    // ------------------------------------------------------------------------- free space

    @Test
    fun `fit check leaves headroom for the temporary copy`() {
        assertTrue(OutputEstimator.fitsIn(1_000_000_000, 100_000_000))
        assertFalse(OutputEstimator.fitsIn(100_000_000, 100_000_000))
        // A device that only holds the output itself is not enough (1.15x + 50 MB)
        assertFalse(OutputEstimator.fitsIn(115_000_000, 100_000_000))
        assertTrue(OutputEstimator.fitsIn(180_000_000, 100_000_000))
    }

    @Test
    fun `remux estimate is the source size`() {
        val result = OutputEstimator.estimate(ProcessingSpec.Remux(Container.MKV), source)
        assertEquals(source.sizeBytes, result.sizeBytes)
        assertEquals(EstimateResult.Confidence.HIGH, result.confidence)
    }
}
