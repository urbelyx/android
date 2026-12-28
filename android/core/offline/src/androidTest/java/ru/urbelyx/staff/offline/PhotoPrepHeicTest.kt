package ru.urbelyx.staff.offline

import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** HEIC открывает только сам Android, поэтому проверка на устройстве или эмуляторе. Картинка нарисована: слева красное, справа синее. */
@RunWith(AndroidJUnit4::class)
class PhotoPrepHeicTest {
    @Test fun heicBecomesJpegWithTheSamePicture() {
        assumeTrue("HEIC — с Android 9", Build.VERSION.SDK_INT >= 28)
        val heic = InstrumentationRegistry.getInstrumentation().context.assets.open("photo-sample.heic").use { it.readBytes() }
        val ready = PhotoPrep.toJpeg(heic)
        assertEquals(listOf(0xFF, 0xD8, 0xFF), ready.take(3).map { it.toInt() and 0xFF })
        val photo = BitmapFactory.decodeByteArray(ready, 0, ready.size)
        assertEquals(320 to 200, photo.width to photo.height)
        assertTrue(Color.red(photo.getPixel(60, 100)) > 180 && Color.blue(photo.getPixel(60, 100)) < 80)
        assertTrue(Color.blue(photo.getPixel(260, 100)) > 180 && Color.red(photo.getPixel(260, 100)) < 80)
    }
}
