package com.example.toolbox.data.engine

import android.content.Context
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.Crop
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.toolbox.domain.model.ProcessingSpec
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Hardware accelerated pipeline on top of the Media3 `Transformer` (MediaCodec -> DSP/GPU).
 *
 * Used where the platform encoder is both faster and better than a software fallback:
 * trimming, merging, geometry (crop / rotate / flip), speed changes and mute. Everything else
 * runs through the bundled FFmpeg build.
 */
@UnstableApi
@OptIn(markerClass = [UnstableApi::class, ExperimentalApi::class])
@Singleton
class Media3Engine @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    data class Request(
        val inputs: List<Uri>,
        val outputPath: String,
        val stage: String = "Exporting",
        /** Frame accurate cut applied through `MediaItem` clipping (end is exclusive). */
        val clipStartMs: Long? = null,
        val clipEndMs: Long? = null,
        /** Optional video effects (crop, rotation, colour). */
        val effects: List<Effect> = emptyList(),
        val removeAudio: Boolean = false,
        /** Playback speed, 1f = unchanged. */
        val speed: Float = 1f,
        /** Turns on Media3's lossless MP4 trim optimization when available. */
        val enableTrimOptimization: Boolean = false,
    )

    suspend fun export(request: Request, onProgress: (Float, String) -> Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        val progressHolder = ProgressHolder()
        var transformer: Transformer? = null
        var reportedProgress = 0

        val progressTicker = object : Runnable {
            override fun run() {
                val current = transformer ?: return
                if (reportedProgress >= 100) return
                val state = current.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val value = progressHolder.progress
                    if (value > reportedProgress) {
                        reportedProgress = value
                        onProgress(value / 100f, request.stage)
                    }
                }
                mainHandler.postDelayed(this, 250L)
            }
        }

        try {
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation {
                    mainHandler.post { runCatching { transformer?.cancel() } }
                }

                mainHandler.post {
                    if (!continuation.isActive) return@post
                    try {
                        val builder = Transformer.Builder(context)
                            .setLooper(Looper.getMainLooper())
                            .setVideoMimeType(MediaFormat.MIMETYPE_VIDEO_AVC)
                            .setAudioMimeType(MediaFormat.MIMETYPE_AUDIO_AAC)
                            .addListener(object : Transformer.Listener {
                                override fun onCompleted(
                                    composition: Composition,
                                    result: ExportResult,
                                ) {
                                    if (continuation.isActive) continuation.resume(Unit)
                                }

                                override fun onError(
                                    composition: Composition,
                                    result: ExportResult,
                                    exception: ExportException,
                                ) {
                                    if (continuation.isActive) {
                                        continuation.resumeWithException(exception)
                                    }
                                }
                            })
                        if (request.enableTrimOptimization) {
                            builder.experimentalSetTrimOptimizationEnabled(true)
                        }
                        val built = builder.build()
                        transformer = built

                        val items = request.inputs.map { uri -> buildItem(uri, request) }
                        val sequence = EditedMediaItemSequence.Builder(items).build()
                        built.start(
                            Composition.Builder(listOf(sequence)).build(),
                            request.outputPath,
                        )
                        mainHandler.postDelayed(progressTicker, 250L)
                    } catch (error: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            }
        } finally {
            mainHandler.removeCallbacks(progressTicker)
        }
        onProgress(1f, request.stage)
    }

    private fun buildItem(uri: Uri, request: Request): EditedMediaItem {
        val mediaItemBuilder = MediaItem.Builder().setUri(uri)
        val startMs = request.clipStartMs
        val endMs = request.clipEndMs
        if (startMs != null || endMs != null) {
            mediaItemBuilder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().apply {
                    startMs?.let { setStartPositionMs(it) }
                    endMs?.let { setEndPositionMs(it) }
                }.build(),
            )
        }

        val itemBuilder = EditedMediaItem.Builder(mediaItemBuilder.build())
        if (request.effects.isNotEmpty()) {
            itemBuilder.setEffects(Effects(emptyList(), request.effects))
        }
        if (request.removeAudio) itemBuilder.setRemoveAudio(true)
        if (request.speed != 1f) itemBuilder.setSpeed(constantSpeed(request.speed))
        return itemBuilder.build()
    }

    /** A [SpeedProvider] that never changes speed. */
    private fun constantSpeed(speed: Float): SpeedProvider = object : SpeedProvider {
        override fun getSpeed(timeUs: Long): Float = speed
        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
    }

    // ----------------------------------------------------------------------- effect builders

    /**
     * Crop rectangle expressed with the same 0..1 fractions the UI uses.
     * Media3's [Crop] takes normalized `[-1..1]` coordinates as `(left, right, bottom, top)`.
     */
    fun cropEffect(
        xFraction: Float,
        yFraction: Float,
        widthFraction: Float,
        heightFraction: Float,
    ): Crop {
        val left = (-1f + 2f * xFraction).coerceIn(-1f, 1f)
        val right = (-1f + 2f * (xFraction + widthFraction)).coerceIn(-1f, 1f)
        val top = (1f - 2f * yFraction).coerceIn(-1f, 1f)
        val bottom = (1f - 2f * (yFraction + heightFraction)).coerceIn(-1f, 1f)
        return Crop(left, right, bottom, top)
    }

    /** Rotation plus optional mirroring. */
    fun rotationEffect(rotationDegrees: Int, flipHorizontal: Boolean, flipVertical: Boolean): Effect =
        ScaleAndRotateTransformation.Builder()
            .setRotationDegrees(((rotationDegrees % 360) + 360).toFloat() % 360f)
            .setScale(if (flipHorizontal) -1f else 1f, if (flipVertical) -1f else 1f)
            .build()

    /** Media3 equivalent of FFmpeg's `eq=` filter. */
    fun colorEffects(brightness: Float, contrast: Float, saturation: Float): List<Effect> {
        val effects = mutableListOf<Effect>()
        if (brightness != 0f) effects += Brightness(1f + brightness.coerceIn(-1f, 1f))
        if (contrast != 1f) effects += Contrast(contrast.coerceIn(0f, 3f))
        if (saturation != 1f) {
            effects += HslAdjustment.Builder()
                .adjustSaturation((saturation - 1f).coerceIn(-1f, 2f))
                .build()
        }
        return effects
    }

    /** Builds the effect list for a crop/rotate/flip job. */
    fun effectsFor(spec: ProcessingSpec.Crop): List<Effect> {
        val effects = mutableListOf<Effect>()
        val rotated = ((spec.rotationDegrees % 360) + 360) % 360
        if (rotated != 0 || spec.flipHorizontal || spec.flipVertical) {
            effects += rotationEffect(rotated, spec.flipHorizontal, spec.flipVertical)
        }
        if (spec.widthFraction < 1f || spec.heightFraction < 1f) {
            effects += cropEffect(
                spec.xFraction,
                spec.yFraction,
                spec.widthFraction,
                spec.heightFraction,
            )
        }
        return effects
    }
}
