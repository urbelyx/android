package ru.urbelyx.staff.push

import android.content.Intent
import ru.urbelyx.staff.offline.NoticeOpen
import ru.urbelyx.staff.offline.NoticeOpen.Companion.EXTRA_APPLICATION
import ru.urbelyx.staff.offline.NoticeOpen.Companion.EXTRA_REQUEST
import ru.urbelyx.staff.offline.NoticeOpen.Companion.EXTRA_SCREEN
import ru.urbelyx.staff.offline.NoticeOpen.Companion.EXTRA_SIGNAL
import ru.urbelyx.staff.offline.NoticeOpen.Companion.EXTRA_TYPE

/** Что открыть по нажатию на уведомление. Передаётся в MainActivity через extras намерения. */
data class StaffPushOpen(val screen: String, val applicationId: Long?, val requestId: String, val type: String, val signalId: String = "") {
    companion object {
        fun put(intent: Intent, message: StaffPushMessage): Intent =
            NoticeOpen(message.screen, message.applicationId, message.requestId, message.type, message.signalId).put(intent)

        /** null — намерение не от уведомления. */
        fun from(intent: Intent?): StaffPushOpen? {
            val screen = intent?.getStringExtra(EXTRA_SCREEN) ?: return null
            return StaffPushOpen(screen, intent.getLongExtra(EXTRA_APPLICATION, 0L).takeIf { it > 0 },
                intent.getStringExtra(EXTRA_REQUEST).orEmpty(), intent.getStringExtra(EXTRA_TYPE).orEmpty(), intent.getStringExtra(EXTRA_SIGNAL).orEmpty())
        }

        fun clear(intent: Intent?) { intent?.removeExtra(EXTRA_SCREEN); intent?.removeExtra(EXTRA_APPLICATION); intent?.removeExtra(EXTRA_REQUEST); intent?.removeExtra(EXTRA_TYPE); intent?.removeExtra(EXTRA_SIGNAL) }
    }
}
