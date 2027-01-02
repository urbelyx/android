package ru.urbelyx.staff.push

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import androidx.core.app.NotificationManagerCompat

/** Услышит ли человек аварию при нынешних настройках Android. Разрешение на уведомления — ещё не всё: канал выключают отдельно. */
enum class EmergencyAlerts {
    HEARD, ALL_OFF, CHANNEL_OFF, SILENT, DO_NOT_DISTURB, VOLUME_OFF;

    companion object {
        fun of(context: Context): EmergencyAlerts {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return HEARD
            val channel = manager.getNotificationChannel(StaffPushChannel.INCIDENT.id)
            return decide(NotificationManagerCompat.from(context).areNotificationsEnabled(), channel?.importance, channel?.sound != null,
                manager.currentInterruptionFilter, channel?.canBypassDnd() == true, volumeOff(context))
        }

        /** Громкость уведомлений на нуле или телефон на вибрации: авария придёт молча, хотя в настройках приложения всё включено. */
        private fun volumeOff(context: Context): Boolean {
            val audio = context.getSystemService(AudioManager::class.java) ?: return false
            return audio.ringerMode != AudioManager.RINGER_MODE_NORMAL || audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0
        }

        /** [importance] null — канала ещё нет: его создаёт запуск приложения, настроек человека в нём быть не может. */
        internal fun decide(enabled: Boolean, importance: Int?, sound: Boolean, filter: Int, bypassDnd: Boolean, volumeOff: Boolean): EmergencyAlerts = when {
            !enabled -> ALL_OFF
            importance == NotificationManager.IMPORTANCE_NONE -> CHANNEL_OFF
            importance != null && (importance < NotificationManager.IMPORTANCE_DEFAULT || !sound) -> SILENT
            filter != NotificationManager.INTERRUPTION_FILTER_ALL && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN && !bypassDnd -> DO_NOT_DISTURB
            volumeOff -> VOLUME_OFF
            else -> HEARD
        }
    }
}
