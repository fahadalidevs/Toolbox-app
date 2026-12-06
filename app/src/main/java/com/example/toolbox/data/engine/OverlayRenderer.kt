package com.example.toolbox.data.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import com.example.toolbox.domain.model.ProcessingSpec
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Renders the assets FFmpeg stamps onto the video (captions and logo watermarks).
 *
 * Doing it with Android's text/image pipeline instead of FFmpeg's `drawtext`/`libass` avoids
 * fontconfig entirely: any system font and any emoji work, and the result is a plain RGBA PNG.
 */
@Singleton
class OverlayRenderer @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** Writes an RGBA PNG containing the caption, sized against the video frame. */
    suspend fun renderText(
        spec: ProcessingSpec.TextOverlay,
        frameWidth: Int,
        frameHeight: Int,
        target: File,
    ): File = withContext(Dispatchers.Default) {
        val safeHeight = frameHeight.coerceAtLeast(2)
        val safeWidth = frameWidth.coerceAtLeast(2)
        val textSizePx = (spec.textFraction * safeHeight).coerceIn(10f, safeHeight / 2f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = textSizePx
            color = spec.colorArgb
            typeface = Typeface.create(
                Typeface.DEFAULT,
                if (spec.bold) Typeface.BOLD else Typeface.NORMAL,
            )
            textAlign = Paint.Align.LEFT
            setShadowLayer(textSizePx / 10f, 0f, textSizePx / 24f, 0x80000000.toInt())
        }

        val lines = spec.text.split('\n')
        val maxWidth = lines.maxOfOrNull { paint.measureText(it) } ?: 1f
        val lineHeight = textSizePx * 1.35f
        val padX = textSizePx * 0.35f
        val padY = textSizePx * 0.3f

        val width = (maxWidth + padX * 2f).toInt().coerceAtMost(safeWidth * 2)
        val height = (lines.size * lineHeight + padY * 2f).toInt().coerceAtLeast(1)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        if (spec.backgroundArgb != 0x00000000) {
            val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.backgroundArgb }
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), padY, padY, background)
        }

        var baseline = padY + textSizePx * 0.95f
        lines.forEach { line ->
            canvas.drawText(line, padX, baseline, paint)
            baseline += lineHeight
        }

        writePng(bitmap, target)
        bitmap.recycle()
        target
    }

    /** Scales + fades the user's logo and writes it as an RGBA PNG. */
    suspend fun renderImage(
        spec: ProcessingSpec.ImageWatermark,
        frameWidth: Int,
        frameHeight: Int,
        target: File,
    ): File = withContext(Dispatchers.Default) {
        val safeWidth = frameWidth.coerceAtLeast(2)
        val safeHeight = frameHeight.coerceAtLeast(2)
        val source = decodeSampled(spec.imageUri, safeWidth, safeHeight) ?: return@withContext target

        val targetWidth = (spec.sizeFraction * safeWidth).toInt().coerceIn(8, safeWidth * 2)
        val scale = targetWidth.toFloat() / source.width
        val targetHeight = (source.height * scale).toInt().coerceAtLeast(1)

        val scaled = Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
        if (scaled != source) source.recycle()

        val alpha = (spec.opacity.coerceIn(0f, 1f) * 255).toInt()
        val bitmap = if (alpha >= 255) {
            scaled
        } else {
            val faded = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(faded)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            paint.alpha = alpha
            canvas.drawBitmap(scaled, 0f, 0f, paint)
            scaled.recycle()
            faded
        }

        writePng(bitmap, target)
        bitmap.recycle()
        target
    }

    private fun writePng(bitmap: Bitmap, target: File) {
        target.parentFile?.mkdirs()
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun decodeSampled(uri: Uri, maxWidth: Int, maxHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(descriptorPath(uri), bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return runCatching {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxWidth * 3 ||
            bounds.outHeight / sampleSize > maxHeight * 3
        ) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull()
    }

    /** File-system path for `file://` URIs, null for `content://`. */
    private fun descriptorPath(uri: Uri): String? =
        if (uri.scheme == "file") uri.path else null

    companion object {
        /** Draws a translucent black plate - reused by the sample text preview. */
        fun dim(canvas: Canvas, w: Float, h: Float, alpha: Int = 0x66) {
            val paint = Paint().apply { color = (alpha shl 24) }
            canvas.drawRect(0f, 0f, w, h, paint)
        }
    }
}
