package ru.urbelyx.staff.offline

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Что открыть по нажатию на уведомление. Одинаково для мгновенных уведомлений (core:push) и фоновой проверки:
 * MainActivity читает эти поля через StaffPushOpen.
 */
data class NoticeOpen(val screen: String, val applicationId: Long? = null, val requestId: String = "", val type: String = "", val signalId: String = "") {
    fun put(intent: Intent): Intent = intent
        .putExtra(EXTRA_SCREEN, screen)
        .putExtra(EXTRA_APPLICATION, applicationId ?: 0L)
        .putExtra(EXTRA_REQUEST, requestId)
        .putExtra(EXTRA_TYPE, type)
        .putExtra(EXTRA_SIGNAL, signalId)

    companion object {
        const val EXTRA_SCREEN = "ru.urbelyx.staff.push.SCREEN"
        const val EXTRA_APPLICATION = "ru.urbelyx.staff.push.APPLICATION_ID"
        const val EXTRA_REQUEST = "ru.urbelyx.staff.push.REQUEST_ID"
        const val EXTRA_TYPE = "ru.urbelyx.staff.push.TYPE"
        const val EXTRA_SIGNAL = "ru.urbelyx.staff.push.SIGNAL_ID"
    }
}

/** Уже показанные уведомления в шторке: пометить сигнал, убрать законченное, убрать всё при выходе. */
object WorkNotices {
    /** Канал аварий: им пользуются оба пути, поэтому выключатель в настройках Android у аварии один. */
    const val EMERGENCY_CHANNEL = "incident"
    private const val SIGNAL_MARK = "ru.urbelyx.staff.signal"
    /** Ядро отдаёт не больше стольких сигналов: список полон — чего в нём нет, неизвестно. */
    private const val SIGNALS_LIMIT = 500

    /**
     * Пометка, по которой уведомление потом убирают. У каждой аварии своя группа: общую группу Android собирает сам, и одно
     * нажатие на неё открывало список и стирало все аварии разом, вместе с непринятыми.
     */
    fun markSignal(builder: NotificationCompat.Builder, signalId: String, emergency: Boolean): NotificationCompat.Builder {
        if (signalId.isEmpty()) return builder
        if (emergency) builder.setGroup("signal:$signalId")
        return builder.addExtras(Bundle().apply { putString(SIGNAL_MARK, signalId) })
    }

    /** Вход закончился: в шторке не остаётся ничего от прежнего человека. */
    fun clear(context: Context) = NotificationManagerCompat.from(context).cancelAll()

    /**
     * Сигнал приняли, сняли или закончили: его уведомление больше не висит. [waiting] — номера сигналов, которые ещё ждут.
     * [askedAt] — когда спросили ядро: пришедшее позже в ответ попасть не могло, его не трогаем.
     */
    fun keepWaitingSignals(context: Context, waiting: Set<String>, total: Int, askedAt: Long) {
        if (total >= SIGNALS_LIMIT) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.activeNotifications }.getOrNull().orEmpty()
            .filter { finished(signalOf(it.notification), it.postTime, waiting, askedAt) }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    internal fun finished(signalId: String?, postedAt: Long, waiting: Set<String>, askedAt: Long) =
        signalId != null && signalId !in waiting && postedAt < askedAt

    private fun signalOf(notification: Notification): String? = notification.extras?.getString(SIGNAL_MARK)
}
