package ru.urbelyx.staff

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.design.StaffLanguage

@RunWith(AndroidJUnit4::class)
class StaffLanguageTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("Asia/Yekaterinburg")
    private val now = Instant.parse("2026-11-04T20:00:00Z")

    @Test
    fun formatsApiTimestampsInDeviceZoneWithTodayYesterdayAndYear() {
        assertEquals("Сегодня, 02:30", StaffLanguage.dateTime(context, "2026-11-04T21:30:14.938Z", now, zone))
        assertEquals("Вчера, 23:14", StaffLanguage.dateTime(context, "2026-11-04T18:14:14.938Z", now, zone))
        assertEquals("4 ноября 2025, 23:14", StaffLanguage.dateTime(context, "2025-11-04T18:14:14.938Z", now, zone))
        assertEquals("Сегодня", StaffLanguage.dateTime(context, "2026-11-05", now, zone))
        assertFalse(StaffLanguage.dateTime(context, "2026-11-04T18:14:14.938Z", now, zone).contains("T"))
    }

    @Test
    fun mapsUnknownTechnicalValuesAndExceptionsToSafeRussianCopy() {
        assertEquals(context.getString(R.string.staff_status_unknown), StaffLanguage.status(context, "SERVER_PRIVATE_STATE"))
        val technical = IllegalStateException("SQLCipher UUID worker_mobile_operations")
        assertEquals(context.getString(R.string.staff_error_action_failed), StaffLanguage.error(context, cause = technical))
        assertFalse(StaffLanguage.error(context, cause = technical).contains("SQLCipher"))
    }
}
