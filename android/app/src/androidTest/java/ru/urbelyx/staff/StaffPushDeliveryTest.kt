package ru.urbelyx.staff

import android.app.NotificationManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.push.StaffPush
import ru.urbelyx.staff.push.StaffPushChannel

/**
 * Push от Core на настоящем Android (эмулятор): уведомление в своём канале, на заблокированном экране — только
 * нейтральная строка; «вход завершён из панели» очищает сохранённый вход. Сеть и ключи поставщиков не нужны:
 * проверяется общий обработчик, в который FCM и RuStore отдают data.
 */
@RunWith(AndroidJUnit4::class)
class StaffPushDeliveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before fun signedIn() {
        manager.cancelAll()
        SessionVault(context).writeMobileSession("synthetic-push-session-token", BuildConfig.STAFF_SERVER_URL, "worker")
    }

    @After fun cleanUp() { manager.cancelAll(); SessionVault(context).clear() }

    @Test fun assignedWorkIsShownInItsChannelWithoutDetailsOnTheLockScreen() {
        StaffPush.handle(context, mapOf("type" to "assigned", "channel" to "assigned", "screen" to "application",
            "title" to "Новая заявка № 2611-0042", "body" to "Протечка", "lockText" to "Новая заявка", "applicationId" to "42"))
        // NotificationManager публикует асинхронно: ждём до 5 секунд, а не читаем сразу.
        val deadline = System.currentTimeMillis() + 5_000
        var shown = manager.activeNotifications.singleOrNull { it.notification.channelId == "assigned" }
        while (shown == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(100)
            shown = manager.activeNotifications.singleOrNull { it.notification.channelId == "assigned" }
        }
        assertNotNull("notification in the «Новые заявки» channel", shown)
        val notification = shown!!.notification
        assertEquals("Новая заявка № 2611-0042", notification.extras.getCharSequence("android.title").toString())
        assertEquals(android.app.Notification.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals("Новая заявка", notification.publicVersion.extras.getCharSequence("android.text").toString())
        assertEquals(ru.urbelyx.staff.brand.Brand.NAME, notification.publicVersion.extras.getCharSequence("android.title").toString())
        assertNotNull("tap opens the app", notification.contentIntent)
        assertTrue(StaffPushChannel.entries.all { manager.getNotificationChannel(it.id) != null })
        assertEquals(NotificationManager.IMPORTANCE_HIGH, manager.getNotificationChannel("resident_handoff").importance)
    }

    @Test fun signedOutPhoneShowsNoWorkAndRevokedSessionSignsOut() {
        StaffPush.handle(context, mapOf("type" to "session_revoked", "sessionKind" to "worker"))
        assertNull(SessionVault(context).read())
        StaffPush.handle(context, mapOf("type" to "assigned", "applicationId" to "43", "title" to "Новая заявка № 43"))
        Thread.sleep(1_000) // успела бы появиться, если бы её показали
        assertTrue("no work notifications after sign-out", manager.activeNotifications.none { it.notification.channelId == "assigned" })
    }

    @Test fun revokeForAnotherContourIsIgnored() {
        StaffPush.handle(context, mapOf("type" to "session_revoked", "sessionKind" to "staff"))
        assertEquals("synthetic-push-session-token", SessionVault(context).read())
    }
}
