package ru.urbelyx.app.tasks

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Подготовка снимка к отправке: поворот по EXIF, не больше [MAX_SIDE] точек по длинной стороне, JPEG.
 * Заново сжатый JPEG не несёт ни места съёмки, ни сведений о телефоне.
 */
object PhotoPrep {
    const val MAX_SIDE = 2000
    private const val QUALITY = 85

    fun jpeg(resolver: ContentResolver, uri: Uri): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Не удалось прочитать снимок" }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(max(bounds.outWidth, bounds.outHeight), MAX_SIDE) }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: error("Не удалось прочитать снимок")
        val degrees = resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        val ready = scaleAndRotate(decoded, degrees)
        return ByteArrayOutputStream().use { out ->
            ready.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
            out.toByteArray()
        }
    }

    /** Уменьшенная картинка для списка — по байтам снимка с сервера. */
    fun thumbnail(bytes: ByteArray, side: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(max(bounds.outWidth, bounds.outHeight), side) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** Наибольшая степень двойки, при которой сторона ещё не меньше [target]. */
    fun sampleSize(longSide: Int, target: Int): Int {
        var size = 1
        while (longSide / (size * 2) >= target) size *= 2
        return size
    }

    private fun scaleAndRotate(source: Bitmap, degrees: Int): Bitmap {
        val long = max(source.width, source.height)
        val scale = if (long > MAX_SIDE) MAX_SIDE.toFloat() / long else 1f
        if (scale == 1f && degrees == 0) return source
        val matrix = Matrix().apply { postScale(scale, scale); postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            .also { if (it !== source) source.recycle() }
    }

}
