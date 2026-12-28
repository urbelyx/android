package ru.urbelyx.staff.offline

import android.annotation.TargetApi
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/** Файл не открывается как снимок: повреждён, слишком большой или такой вид этот телефон не читает. */
class UnreadablePhotoException(cause: Throwable? = null) : Exception("Снимок не открывается. Выберите другое фото.", cause)

/**
 * Снимок к отчёту — всегда JPEG: сервер принимает только JPEG и PNG до 8 МБ, а телефоны снимают и в HEIC, и по 20 МБ.
 * Вид файла узнаём по содержимому, а не по названию: HEIC с расширением .jpg сервер тоже не примет.
 *
 * [MAX_SIDE] 2560 точек и качество [JPEG_QUALITY]: цифры счётчика и пломбы читаются, снимок занимает около 1–2 МБ.
 * JPEG, который уже помещается, не пережимаем: каждое пережатие портит картинку.
 */
object PhotoPrep {
    const val JPEG = "image/jpeg"
    const val MAX_SIDE = 2560
    const val JPEG_QUALITY = 85
    /** Больше не читаем: файл целиком лежит в памяти телефона. */
    const val MAX_SOURCE_BYTES = 40 * 1024 * 1024

    fun toJpeg(source: ByteArray): ByteArray {
        if (source.isEmpty() || source.size > MAX_SOURCE_BYTES) throw UnreadablePhotoException()
        return try {
            if (fits(source)) source
            else encode(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) decode(source) else decodeBeforeAndroid9(source))
        } catch (failure: UnreadablePhotoException) {
            throw failure
        } catch (failure: Exception) {
            throw UnreadablePhotoException(failure)
        } catch (failure: OutOfMemoryError) {
            throw UnreadablePhotoException(failure)
        }
    }

    private fun isJpeg(bytes: ByteArray) =
        bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()

    private fun fits(source: ByteArray): Boolean {
        if (!isJpeg(source) || source.size > WorkerOfflineRepository.MAX_PHOTO_BYTES) return false
        val size = sizeOf(source)
        return size.outWidth > 0 && max(size.outWidth, size.outHeight) <= MAX_SIDE
    }

    private fun sizeOf(source: ByteArray) = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(source, 0, source.size, this)
    }

    /** Поворот снимка (EXIF, HEIC) ImageDecoder учитывает сам. Недокачанный файл — ошибка, а не снимок с серой половиной. */
    @TargetApi(Build.VERSION_CODES.P)
    private fun decode(source: ByteArray): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(source))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            // Телефоны снимают и в широкой гамме: без перевода цвета в панели были бы блёклыми.
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val longest = max(info.size.width, info.size.height)
            if (longest > MAX_SIDE) decoder.setTargetSize(scaled(info.size.width, longest), scaled(info.size.height, longest))
        }

    private fun scaled(side: Int, longest: Int) = (side.toDouble() * MAX_SIDE / longest).roundToInt().coerceAtLeast(1)

    /** Android 8: ImageDecoder ещё нет, поворот применяем сами. */
    internal fun decodeBeforeAndroid9(source: ByteArray): Bitmap {
        val size = sizeOf(source)
        if (size.outWidth <= 0 || size.outHeight <= 0) throw UnreadablePhotoException()
        var sample = 1
        while (max(size.outWidth, size.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val raw = BitmapFactory.decodeByteArray(source, 0, source.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw UnreadablePhotoException()
        val matrix = Matrix()
        val scale = MAX_SIDE.toFloat() / max(raw.width, raw.height)
        if (scale < 1f) matrix.postScale(scale, scale)
        turn(matrix, if (isJpeg(source)) ExifInterface(ByteArrayInputStream(source)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) else 1)
        return if (matrix.isIdentity) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
    }

    private fun turn(matrix: Matrix, orientation: Int) {
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        }
        if (orientation in setOf(ExifInterface.ORIENTATION_FLIP_HORIZONTAL, ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE)) {
            matrix.postScale(-1f, 1f)
        }
    }

    /** Прозрачное становится белым: в JPEG прозрачности нет, без этого фон вышел бы чёрным. */
    internal fun encode(photo: Bitmap): ByteArray {
        val plain = if (!photo.hasAlpha() && photo.config == Bitmap.Config.ARGB_8888) photo
        else Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(photo, 0f, 0f, null) }
        }
        val output = ByteArrayOutputStream()
        val written = plain.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
        if (plain !== photo) plain.recycle()
        photo.recycle()
        if (!written) throw UnreadablePhotoException()
        return output.toByteArray()
    }
}
