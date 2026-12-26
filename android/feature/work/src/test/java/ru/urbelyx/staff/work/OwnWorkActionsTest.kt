package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.WorkerApplication

/** Своя заявка мастера и телефон жителя: видны ровно тогда, когда положено. Данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class OwnWorkActionsTest {
    @get:Rule val compose = createComposeRule()

    private val master = StaffMobileSession("t", 7, "m", "Мастер", setOf(OWN_WORK_CAPABILITY, "application.update"), listOf(3))
    private fun app(status: String, assignee: Long? = 7) = ForemanApplication(1, "№1", status, "normal", "Т", "А", "", "", "", "", 3, "ЖЭУ", assignee, "", "")

    @Test fun onlyOwnOpenTaskCanBeWorked() {
        listOf("new", "in_progress", "needs_clarification").forEach { assertTrue(it, canWorkOn(app(it), master)) }
        listOf("awaiting_review", "closed", "cancelled").forEach { assertFalse(it, canWorkOn(app(it), master)) }
        assertFalse("назначена другому", canWorkOn(app("new", assignee = 8), master))
        assertFalse("ни на кого", canWorkOn(app("new", assignee = null), master))
        assertFalse("нет права", canWorkOn(app("new"), master.copy(capabilities = setOf("application.update"))))
    }

    @Test fun startThenReportWhatWasDone() {
        val done = mutableListOf<String>()
        var started = 0
        compose.setContent { StaffUiTheme(dark = false) { Column { OwnWorkActions(app("new"), enabled = true, onStart = { started++ }, onComplete = { text, _ -> done += text }) } } }
        compose.onNodeWithTag("own_work_start").performClick()
        assertEquals(1, started)
        compose.onNodeWithTag("own_work_complete").performClick()
        compose.onNodeWithTag("own_work_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("own_work_result").performTextInput("Заменил кран")
        compose.onNodeWithTag("own_work_confirm").assertIsEnabled().performClick()
        assertEquals(listOf("Заменил кран"), done)
    }

    private fun card(phone: String, revoked: Boolean) = compose.setContent { StaffUiTheme(dark = false) {
        DetailScreen(details = ApplicationDetails(WorkerApplication(1, "№1", "Течь", "normal", "in_progress", "ул. Учебная, 1", "", "", "", "", "", "", "", "", residentPhone = phone), emptyList()),
            busy = false, error = null, notice = null, onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _, _ -> }, draft = null, queued = emptyList(),
            attachmentCount = 0, offline = false, accessRevoked = revoked, onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
    } }

    @Test fun acceptedTaskShowsResidentPhone() { card("+70000000001", revoked = false); compose.onNodeWithTag("call_resident").assertExists() }
    @Test fun noPhoneNoButton() { card("", revoked = false); compose.onNodeWithTag("call_resident").assertDoesNotExist() }
    @Test fun formerAssigneeHasNoPhone() { card("+70000000001", revoked = true); compose.onNodeWithTag("call_resident").assertDoesNotExist() }
}
