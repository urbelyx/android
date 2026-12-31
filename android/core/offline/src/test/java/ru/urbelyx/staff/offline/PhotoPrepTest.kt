package ru.urbelyx.staff.offline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Снимок к отчёту уходит в том виде, который принимает сервер. Картинки нарисованы здесь же; HEIC — в PhotoPrepHeicTest на устройстве. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoPrepTest {

    /** Левая половина красная, правая синяя: видно, если снимок повернулся или отразился. */
    private fun picture(width: Int, height: Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
        Canvas(it).apply {
            drawColor(Color.BLUE)
            drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = Color.RED })
        }
    }

    private fun Bitmap.bytes(format: Bitmap.CompressFormat, quality: Int = 90): ByteArray =
        ByteArrayOutputStream().also { assertTrue(compress(format, quality, it)) }.toByteArray()

    private fun open(bytes: ByteArray): Bitmap {
        assertEquals("вид файла — JPEG", listOf(0xFF, 0xD8, 0xFF), bytes.take(3).map { it.toInt() and 0xFF })
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)!!
    }

    private fun assertRed(color: Int) = assertTrue("красный: ${Integer.toHexString(color)}", Color.red(color) > 200 && Color.blue(color) < 60)
    private fun assertBlue(color: Int) = assertTrue("синий: ${Integer.toHexString(color)}", Color.blue(color) > 200 && Color.red(color) < 60)

    /** JPEG с пометкой «повернуть на 90° по часовой»: так пишет камера, когда телефон держат вертикально. */
    private fun turned(jpeg: ByteArray): ByteArray {
        val exif = byteArrayOf(
            0xFF.toByte(), 0xE1.toByte(), 0, 34, 'E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0,
            'I'.code.toByte(), 'I'.code.toByte(), 42, 0, 8, 0, 0, 0, 1, 0, 0x12, 1, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0, 0, 0, 0, 0,
        )
        return jpeg.copyOfRange(0, 2) + exif + jpeg.copyOfRange(2, jpeg.size)
    }

    @Test fun anotherFormatBecomesJpegAndIsScaledDown() {
        val ready = PhotoPrep.toJpeg(picture(3200, 2400).bytes(Bitmap.CompressFormat.WEBP_LOSSY))
        val photo = open(ready)
        assertEquals(2560 to 1920, photo.width to photo.height)
        assertTrue(ready.size <= WorkerOfflineRepository.MAX_PHOTO_BYTES)
        assertRed(photo.getPixel(200, 900)); assertBlue(photo.getPixel(2300, 900))
    }

    @Test fun smallPhotoIsNotEnlarged() {
        val photo = open(PhotoPrep.toJpeg(picture(640, 480).bytes(Bitmap.CompressFormat.PNG)))
        assertEquals(640 to 480, photo.width to photo.height)
    }

    @Test fun transparentBackgroundBecomesWhite() {
        val clear = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val color = open(PhotoPrep.toJpeg(clear.bytes(Bitmap.CompressFormat.PNG))).getPixel(32, 32)
        assertTrue(Integer.toHexString(color), Color.red(color) > 250 && Color.green(color) > 250 && Color.blue(color) > 250)
    }

    @Test fun jpegThatFitsIsNotCompressedAgain() {
        val jpeg = picture(1600, 1200).bytes(Bitmap.CompressFormat.JPEG)
        assertSame(jpeg, PhotoPrep.toJpeg(jpeg))
    }

    @Test fun rotationIsKept() {
        val photo = open(PhotoPrep.toJpeg(turned(picture(3200, 1600).bytes(Bitmap.CompressFormat.JPEG))))
        assertEquals(1280 to 2560, photo.width to photo.height)
        assertRed(photo.getPixel(640, 200)); assertBlue(photo.getPixel(640, 2300))
    }

    @Test fun rotationIsKeptOnAndroid8() {
        val photo = PhotoPrep.decodeBeforeAndroid9(turned(picture(3200, 1600).bytes(Bitmap.CompressFormat.JPEG)))
        assertEquals(1280 to 2560, photo.width to photo.height)
        assertRed(photo.getPixel(640, 200)); assertBlue(photo.getPixel(640, 2300))
    }

    @Test fun brokenFileIsRefusedOnThePhone() {
        val png = picture(640, 480).bytes(Bitmap.CompressFormat.PNG)
        listOf(ByteArray(0), byteArrayOf(1, 2, 3), "не снимок".toByteArray(), png.copyOf(png.size / 2)).forEach { broken ->
            assertThrows(UnreadablePhotoException::class.java) { PhotoPrep.toJpeg(broken) }
        }
    }

    @Test fun chosenPhotoIsStoredAsJpeg() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, OfflineDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repository = WorkerOfflineRepository(context, database, EncryptedAttachmentStore(context) { SecretKeySpec(ByteArray(32) { 7 }, "AES") })
            val profile = repository.saveProfile("https://core.example.test", "worker", "Иван")
            val photo = repository.importPhoto(profile, 41L, picture(640, 480).bytes(Bitmap.CompressFormat.WEBP_LOSSY))
            assertEquals("image/jpeg", photo.mimeType)
            assertEquals(640, open(repository.attachmentStore.read(profile, photo.attachmentId, photo.encryptedPath)).width)
            assertThrows("мимо преобразования чужой вид не сохранить", IllegalArgumentException::class.java) {
                runBlocking { repository.addDraftAttachment(profile, 41L, "image/heic", byteArrayOf(1)) }
            }
            Unit
        } finally { database.close() }
    }
}
