package ru.urbelyx.staff.push

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Test

class EmergencyAlertsTest {
    private fun state(enabled: Boolean = true, importance: Int? = NotificationManager.IMPORTANCE_HIGH, sound: Boolean = true, filter: Int = NotificationManager.INTERRUPTION_FILTER_ALL, bypass: Boolean = false, volumeOff: Boolean = false) =
        EmergencyAlerts.decide(enabled, importance, sound, filter, bypass, volumeOff)

    @Test fun everySwitchThatSilencesAnEmergencyIsNamed() {
        assertEquals(EmergencyAlerts.HEARD, state())
        assertEquals(EmergencyAlerts.HEARD, state(importance = null, sound = false))
        assertEquals(EmergencyAlerts.ALL_OFF, state(enabled = false))
        assertEquals(EmergencyAlerts.CHANNEL_OFF, state(importance = NotificationManager.IMPORTANCE_NONE))
        assertEquals(EmergencyAlerts.SILENT, state(importance = NotificationManager.IMPORTANCE_LOW))
        assertEquals(EmergencyAlerts.SILENT, state(sound = false))
        assertEquals(EmergencyAlerts.DO_NOT_DISTURB, state(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY))
        assertEquals(EmergencyAlerts.HEARD, state(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY, bypass = true))
        assertEquals(EmergencyAlerts.HEARD, state(filter = NotificationManager.INTERRUPTION_FILTER_UNKNOWN))
        assertEquals(EmergencyAlerts.VOLUME_OFF, state(volumeOff = true))
        // «Не беспокоить» само опускает громкость: называем то, что человек включил.
        assertEquals(EmergencyAlerts.DO_NOT_DISTURB, state(filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY, volumeOff = true))
    }
}
