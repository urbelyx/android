package ru.urbelyx.staff.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import ru.urbelyx.staff.brand.Brand

/**
 * Каналы Android: по одному на вид уведомления, чтобы человек мог выключить неважное и оставить срочное.
 * id канала совпадает с полем `channel` push из Core.
 */
enum class StaffPushChannel(val id: String, val title: String, val description: String, val urgent: Boolean) {
    RESIDENT_HANDOFF("resident_handoff", "Житель просит оператора", "Житель в боте просит живого человека — откройте чат", true),
    RESIDENT_REPLY("resident_reply", "Ответы жителей", "Житель ответил на вопрос по заявке", true),
    ASSIGNED("assigned", "Новые заявки", "Вам назначили заявку", true),
    OFFER("offer", "Предложенные заявки", "Вам предложили заявку: примите или откажитесь", true),
    REPORT_RETURNED("report_returned", "Отчёт вернули", "Отчёт вернули на доработку", true),
    REPORT_REVIEW("report_review", "Отчёты на проверку", "Исполнитель отправил отчёт", false),
    UNASSIGNED("unassigned", "Заявки без исполнителя", "Новая заявка в вашем ЖЭУ ждёт назначения", false),
    INCIDENT("incident", "Возможные аварии", "Несколько похожих обращений по одному адресу", true),
    ESCALATED("escalated", "Просрочки и назначения", "Заявка просрочена, никто не взял или нужно решение ответственного", true),
    POWER_JOB("power_job", "Задачи электромонтёру", "Отключить или подключить свет по реестру должников", true),
    TRANSFER("transfer", "Передача заявок", "Заявку передают другому исполнителю или службе", false),
    APP_UPDATE("app_update", "Обновления приложения", "Вышла новая версия ${Brand.IN_TEXT}", false),
    OTHER("other", "Прочие уведомления", "Другие рабочие события", false);

    companion object {
        fun forType(type: String): StaffPushChannel = entries.firstOrNull { it.id == type } ?: OTHER

        /** Создаёт каналы один раз; повторный вызов ничего не меняет (Android хранит выбор человека). */
        fun ensureAll(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannels(entries.map { channel ->
                NotificationChannel(channel.id, channel.title, if (channel.urgent) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = channel.description
                    lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
                }
            })
        }
    }
}
