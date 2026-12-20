package ru.urbelyx.app.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/**
 * Каналы Android — по одному на вид уведомления ядра, чтобы человек мог приглушить неважное и оставить срочное.
 * id совпадает с полем `channel` уведомления ядра.
 */
enum class PushChannel(val id: String, val title: String, val description: String, val urgent: Boolean) {
    LOGIN_REQUEST("login_request", "Вход в панель", "Подтвердите, что это вы входите в панель", true),
    DEVICE_PENDING("device_pending", "Новые телефоны сотрудников", "Сотрудник вошёл с нового телефона — нужно подтвердить", true),
    ASSIGNED("assigned", "Новые заявки", "Вам назначили заявку", true),
    RETURNED("returned", "Возвращённые заявки", "Заявку вернули на доработку", true),
    ESCALATED("escalated", "Заявки ждут", "Заявку никто не взял или она просрочена", true),
    EMERGENCY("emergency", "Возможные аварии", "Несколько обращений по одному дому", true),
    UNASSIGNED("unassigned", "Заявки без исполнителя", "Новая заявка в вашей службе ждёт назначения", false),
    REVIEW("review", "Проверка выполнения", "Исполнитель закрыл заявку — нужно проверить", false),
    OTHER("other", "Прочие уведомления", "Другие рабочие события", false);

    companion object {
        fun byId(id: String?): PushChannel? = entries.firstOrNull { it.id == id && it != OTHER }

        /** Создаёт каналы; повторный вызов ничего не меняет (Android хранит выбор человека). */
        fun ensureAll(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannels(entries.map { c ->
                NotificationChannel(c.id, c.title, if (c.urgent) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = c.description
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                }
            })
        }
    }
}
