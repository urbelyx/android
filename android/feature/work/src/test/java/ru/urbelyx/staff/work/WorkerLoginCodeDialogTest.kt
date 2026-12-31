package ru.urbelyx.staff.work

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffWorker
import ru.urbelyx.staff.network.StaffWorkerCard
import ru.urbelyx.staff.network.StaffWorkerLoad
import ru.urbelyx.staff.network.StaffWorkerLoginCode

/** Мастер показывает исполнителю код входа: QR читается обратно в тот же текст, кнопка есть только у того, кто управляет. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WorkerLoginCodeDialogTest {
    @get:Rule val compose = createComposeRule()

    // «Действует до …» показывается во времени телефона: снимок не должен зависеть от пояса машины, где идут тесты.
    @org.junit.Before fun sibayTime() { java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Yekaterinburg")) }

    private val code = StaffWorkerLoginCode("04567890", "0456 7890", "2030-06-18T12:10:00+05:00")
    private fun worker(active: Boolean = true) = StaffWorker(31, "QA Android Без Пароля", null, listOf(StaffDepartment(1, "ЖЭУ №1")), "available", "Свободен", null,
        true, null, "available", StaffWorkerLoad(0, 0, 0, 0), emptyList(), emptyList(), active)

    @Test fun theQrDecodesBackToTheLoginText() {
        val pixels = loginQrBitmap(code.qrText, 400).toPixelMap()
        val argb = IntArray(pixels.width * pixels.height) { index -> android.graphics.Color.argb(255,
            (pixels[index % pixels.width, index / pixels.width].red * 255).toInt(), (pixels[index % pixels.width, index / pixels.width].green * 255).toInt(),
            (pixels[index % pixels.width, index / pixels.width].blue * 255).toInt()) }
        val decoded = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(pixels.width, pixels.height, argb))))
        assertEquals("URBELYX-STAFF-LOGIN:04567890", decoded.text)
    }

    private fun card(canManage: Boolean, active: Boolean = true, loginCode: StaffWorkerLoginCode? = null, onLoginCode: () -> Unit = {}) = compose.setContent {
        MaterialTheme {
            WorkerCardScreen(card = StaffWorkerCard(worker(active), emptyList()), canManage = canManage, peers = emptyList(), specialtiesCatalog = emptyList(),
                pending = emptyList(), busy = false, error = null, notice = null, onBack = {}, onAvailability = {}, onAbsence = { _, _, _, _ -> },
                onSpecialties = {}, onTransfer = { _, _ -> }, onTestChannel = {}, onUnlinkChannel = {}, onDropPending = {},
                loginCode = loginCode, onLoginCode = onLoginCode)
        }
    }

    @Test fun theMasterOpensTheCodeFromTheWorkerCard() {
        var asked = 0
        card(canManage = true) { asked++ }
        compose.onNodeWithTag("worker_card").performScrollToNode(hasTestTag("worker_login_code"))
        compose.onNodeWithTag("worker_login_code").performClick()
        assertEquals(1, asked)
    }

    /** Мастер людьми не управляет, но заявки раздаёт: видит «Передать…» и открывает заявку, а доступность и код входа нет. */
    @Test fun theMasterHandsOutAndOpensTasksWithoutManagingPeople() {
        var opened = 0L
        val peer = worker().copy(id = 32, name = "QA Второй")
        val task = ru.urbelyx.staff.network.StaffWorkerApplication(101, "№101", "Течь в подвале", "in_progress", null, overdue = false, transferable = true)
        compose.setContent {
            MaterialTheme {
                WorkerCardScreen(card = StaffWorkerCard(worker(), listOf(task)), canManage = false, peers = listOf(peer), specialtiesCatalog = emptyList(),
                    pending = emptyList(), busy = false, error = null, notice = null, onBack = {}, onAvailability = {}, onAbsence = { _, _, _, _ -> },
                    onSpecialties = {}, onTransfer = { _, _ -> }, onTestChannel = {}, onUnlinkChannel = {}, onDropPending = {},
                    canHandOut = true, onOpenApplication = { opened = it })
            }
        }
        compose.onNodeWithTag("worker_card").performScrollToNode(hasTestTag("worker_application_101"))
        compose.onNodeWithTag("worker_application_101").performClick()
        assertEquals(101L, opened)
        assertEquals(1, compose.onAllNodesWithTagCount("worker_transfer"))
        assertEquals(0, compose.onAllNodesWithTagCount("worker_absence"))
        assertEquals(0, compose.onAllNodesWithTagCount("worker_login_code"))
    }

    @Test fun noButtonWithoutManageRightOrForADisabledWorker() {
        card(canManage = false)
        assertTrue(compose.onAllNodesWithTagCount("worker_login_code") == 0)
    }

    @Test fun noButtonForADisabledWorker() {
        card(canManage = true, active = false)
        assertTrue(compose.onAllNodesWithTagCount("worker_login_code") == 0)
    }

    @Test fun dialogShowsDigitsAndQr() {
        card(canManage = true, loginCode = code)
        compose.onNodeWithTag("worker_login_code_digits").assertExists()
        compose.onNodeWithTag("worker_login_code_digits").assertTextEquals("0456", "7890")
        compose.onNodeWithTag("worker_login_code_qr").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/worker_login_code_dialog.png", roborazziOptions = screenshotOptions)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(tag: String) =
        onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size
}
