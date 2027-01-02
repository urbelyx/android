package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.push.StaffPushStatus

/** Пояснение перед запросом разрешения на уведомления и строка «Мгновенные уведомления» на экране готовности. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class NotificationPermissionDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun explainsWhyAndAllowsOrPostpones() {
        var allowed = 0
        var later = 0
        compose.setContent {
            ru.urbelyx.staff.design.ui.StaffUiTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.background(ru.urbelyx.staff.design.ui.staffPalette.canvas).padding(16.dp)) {
                    NotificationPermissionCard(onAllow = { allowed++ }, onLater = { later++ })
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/notification_permission.png", roborazziOptions = screenshotOptions)
        compose.onNodeWithTag("notification_permission_allow").performClick()
        compose.onNodeWithTag("notification_permission_later").performClick()
        assertEquals(1, allowed)
        assertEquals(1, later)
    }

    @Test fun noteSaysWhyAnEmergencyWillNotBeHeardAndOpensSettings() {
        var opened = 0
        val state = androidx.compose.runtime.mutableStateOf(ru.urbelyx.staff.push.EmergencyAlerts.CHANNEL_OFF)
        compose.setContent { ru.urbelyx.staff.design.ui.StaffUiTheme { EmergencyAlertsNote(state.value) { opened++ } } }
        compose.onNodeWithTag("emergency_alerts_settings").performClick()
        assertEquals(1, opened)
        state.value = ru.urbelyx.staff.push.EmergencyAlerts.HEARD
        compose.waitForIdle()
        compose.onNodeWithTag("emergency_alerts_note").assertDoesNotExist()
        val silent = ru.urbelyx.staff.push.EmergencyAlerts.entries.filter { it != ru.urbelyx.staff.push.EmergencyAlerts.HEARD }
        assertEquals(silent.size, silent.mapNotNull(::emergencyAlertsText).toSet().size)
        assertEquals(listOf(ru.urbelyx.staff.push.EmergencyAlerts.VOLUME_OFF), silent.filter { emergencyAlertsSetting(it) == "sound" })
    }

    @Test fun readinessRowIsReadyOnlyWhenPushReallyWorks() {
        assertTrue(pushReadiness(StaffPushStatus.ACTIVE).first)
        for (status in StaffPushStatus.entries.filter { it != StaffPushStatus.ACTIVE }) assertFalse(pushReadiness(status).first)
        assertEquals(StaffPushStatus.entries.size, StaffPushStatus.entries.map { pushReadiness(it).second }.toSet().size)
    }
}

