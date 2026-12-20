package ru.urbelyx.staff

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StaffRoleLanguageScreenshotsTest {
    @get:Rule val compose = createAndroidComposeRule<DebugDemoActivity>()

    @Test
    fun capturesWorkerMasterAndAdsHomeScreens() {
        compose.onNodeWithText("Моя смена").assertIsDisplayed()
        saveScreenshot("worker")

        selectRole("Мастер ЖЭУ")
        compose.onNodeWithText("Работа участка").assertIsDisplayed()
        saveScreenshot("master")

        selectRole("Оператор АДС")
        compose.onNodeWithText("Сводка АДС").assertIsDisplayed()
        saveScreenshot("ads-operator")
    }

    private fun selectRole(role: String) {
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText(role).performClick()
        compose.waitForIdle()
    }

    private fun saveScreenshot(name: String) {
        compose.waitForIdle()
        Thread.sleep(2_000)
        val context = compose.activity
        val resolver = context.contentResolver
        val fileName = "urbelyx-staff-$name.png"
        resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(fileName))
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Screenshot could not be saved")
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            ?: error("Screenshot could not be written")
    }
}
