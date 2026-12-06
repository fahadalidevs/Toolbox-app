package com.example.toolbox.data.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Turns a handful of photos into a numbered sequence of identically sized JPEGs
 * (`img_00000.jpg`, `img_00001.jpg`, ...).
 *
 * FFmpeg's `image2` reader needs every frame to share one resolution, so each photo is
 * centre-cropped ("fill") to a common canvas derived from the first image. Anything else
 * (portrait shot mixed with a landscape shot) would either break the encoder or letterbox
 * with black bars the user never asked for.
 */
@Singleton
class SlideshowPreparer @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    data class Frames(val directory: File, val count: Int)

    /**
     * @param images photo URIs in playback order.
     * @param directory scratch folder for the job (wiped afterwards).
     * @param targetWidth maximum width of a frame; the canvas may end up narrower.
     */
    suspend fun prepare(
        images: List<Uri>,
        directory: File,
        targetWidth: Int,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): Frames = withContext(Dispatchers.Default) {
        require(images.isNotEmpty()) { "slideshow needs at least one photo" }
        directory.mkdirs()
        directory.listFiles()?.forEach { it.delete() }

        val maxWidth = targetWidth.coerceIn(64, 4096)
        var canvasWidth = 0
        var canvasHeight = 0

        images.forEachIndexed { index, uri ->
            onProgress(index.toFloat() / images.size, "Preparing photo ${index + 1}")
            val decoded = decodeSampled(uri, maxWidth) ?: return@forEachIndexed

            if (canvasWidth == 0) {
                canvasWidth = even(decoded.width.coerceAtMost(maxWidth))
                canvasHeight = even(
                    (canvasWidth * decoded.height.toFloat() / decoded.width).roundToInt(),
                ).coerceAtLeast(2)
            }

            val frame = fillCrop(decoded, canvasWidth, canvasHeight)
            if (frame != decoded) decoded.recycle()

            val target = File(directory, "img_%05d.jpg".format(java.util.Locale.US, index))
            FileOutputStream(target).use { out ->
                frame.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            frame.recycle()
        }

        val count = directory.listFiles { file -> file.name.startsWith("img_") }?.size ?: 0
        if (count == 0) {
            throw com.example.toolbox.core.util.ProcessingException.CorruptedInput("one of the selected photos")
        }
        onProgress(1f, "Preparing photo $count")
        Frames(directory, count)
    }

    // ------------------------------------------------------------------------- decoding

    private fun decodeSampled(uri: Uri, maxWidth: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 28) decodeWithImageDecoder(uri, maxWidth) else decodeWithBitmapFactory(uri, maxWidth)
    }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(uri: Uri, maxWidth: Int): Bitmap? {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            var sample = 1
            val width = info.size.width
            val height = info.size.height
            while (width / sample > maxWidth * 2 || height / sample > maxWidth * 2) sample *= 2
            decoder.setTargetSampleSize(sample)
        }
    }

    private fun decodeWithBitmapFactory(uri: Uri, maxWidth: Int): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > maxWidth * 2 || bounds.outHeight / sample > maxWidth * 2) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        return applyExifRotation(bitmap, uri)
    }

    private fun applyExifRotation(bitmap: Bitmap, uri: Uri): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            }
        }
        if (matrix.isIdentity) return bitmap
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                .also { if (it != bitmap) bitmap.recycle() }
        }.getOrDefault(bitmap)
    }

    // -------------------------------------------------------------------------- geometry

    /** Scales the image so it covers the canvas, then crops the overflow from the centre. */
    private fun fillCrop(source: Bitmap, canvasWidth: Int, canvasHeight: Int): Bitmap {
        val scale = max(
            canvasWidth.toFloat() / source.width,
            canvasHeight.toFloat() / source.height,
        )
        val scaledWidth = (source.width * scale).roundToInt().coerceAtLeast(canvasWidth)
        val scaledHeight = (source.height * scale).roundToInt().coerceAtLeast(canvasHeight)
        val scaled = if (scaledWidth != source.width || scaledHeight != source.height) {
            Bitmap.createScaledBitmap(source, scaledWidth, scaledHeight, true)
        } else {
            source
        }

        val left = ((scaledWidth - canvasWidth) / 2f).roundToInt().coerceAtLeast(0)
        val top = ((scaledHeight - canvasHeight) / 2f).roundToInt().coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(scaled, left, top, canvasWidth, canvasHeight)
        if (cropped != scaled) scaled.recycle()
        return cropped
    }

    private fun even(value: Int): Int = (value / 2 * 2).coerceAtLeast(2)
}
