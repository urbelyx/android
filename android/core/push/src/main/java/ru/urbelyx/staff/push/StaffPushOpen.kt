package ru.urbelyx.staff.push

import android.content.Intent

/** Что открыть по нажатию на уведомление. Передаётся в MainActivity через extras намерения. */
data class StaffPushOpen(val screen: String, val applicationId: Long?, val requestId: String, val type: String, val signalId: String = "") {
    companion object {
        private const val EXTRA_SCREEN = "ru.urbelyx.staff.push.SCREEN"
        private const val EXTRA_APPLICATION = "ru.urbelyx.staff.push.APPLICATION_ID"
        private const val EXTRA_REQUEST = "ru.urbelyx.staff.push.REQUEST_ID"
        private const val EXTRA_TYPE = "ru.urbelyx.staff.push.TYPE"
        private const val EXTRA_SIGNAL = "ru.urbelyx.staff.push.SIGNAL_ID"

        fun put(intent: Intent, message: StaffPushMessage): Intent = intent
            .putExtra(EXTRA_SCREEN, message.screen)
            .putExtra(EXTRA_APPLICATION, message.applicationId ?: 0L)
            .putExtra(EXTRA_REQUEST, message.requestId)
            .putExtra(EXTRA_TYPE, message.type)
            .putExtra(EXTRA_SIGNAL, message.signalId)

        /** null — намерение не от уведомления. */
        fun from(intent: Intent?): StaffPushOpen? {
            val screen = intent?.getStringExtra(EXTRA_SCREEN) ?: return null
            return StaffPushOpen(screen, intent.getLongExtra(EXTRA_APPLICATION, 0L).takeIf { it > 0 },
                intent.getStringExtra(EXTRA_REQUEST).orEmpty(), intent.getStringExtra(EXTRA_TYPE).orEmpty(), intent.getStringExtra(EXTRA_SIGNAL).orEmpty())
        }

        fun clear(intent: Intent?) { intent?.removeExtra(EXTRA_SCREEN); intent?.removeExtra(EXTRA_APPLICATION); intent?.removeExtra(EXTRA_REQUEST); intent?.removeExtra(EXTRA_TYPE); intent?.removeExtra(EXTRA_SIGNAL) }
    }
}
