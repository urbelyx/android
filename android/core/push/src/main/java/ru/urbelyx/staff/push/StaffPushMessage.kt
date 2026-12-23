package ru.urbelyx.staff.push

/**
 * Push из Core (docs/staff-push.md): только data, все значения — строки. Адресов, телефонов и имён жителей в нём нет;
 * [lockText] — единственная строка, которая видна на заблокированном экране.
 */
data class StaffPushMessage(
    val type: String,
    val channel: StaffPushChannel,
    val screen: String,
    val title: String,
    val body: String,
    val lockText: String,
    val applicationId: Long?,
    val publicNumber: String,
    val requestId: String,
    val sessionKind: String,
) {
    val isSessionRevoked: Boolean get() = type == TYPE_SESSION_REVOKED

    /**
     * Ключ того же события в фоновой проверке раз в 15 минут (NewWorkNotifications.kt): по нему опрос не звонит второй раз,
     * и оба пути используют один id уведомления — новое заменяет старое, а не дублирует.
     */
    val pollingKey: String? get() {
        val id = applicationId ?: return null
        return when (type) {
            "assigned", "power_job" -> "assigned:$id"
            "report_returned" -> "returned:$id"
            "unassigned" -> "unassigned:$id"
            "report_review" -> "review:$id"
            else -> null
        }
    }

    /** Стабильный id уведомления: одно событие по одной заявке — одна строка в шторке. */
    val notificationKey: String get() = pollingKey ?: listOf(type, applicationId?.toString().orEmpty(), requestId).joinToString(":")

    companion object {
        const val TYPE_SESSION_REVOKED = "session_revoked"
        private val SCREENS = setOf("application", "resident_chat", "home", "none", "login_request")
        private val REQUEST_ID = Regex("^[A-Za-z0-9_-]{1,64}$")

        /**
         * Новое ядро (server/src/modules/push/service/kinds.ts) называет виды и экраны по-своему и шлёт номер задачи
         * в `number` (он же номер заявки в приложении, CoreTasks), а не `applicationId`. Приводим к словам приложения.
         */
        private val CORE_TYPES = mapOf("returned" to "report_returned", "review" to "report_review", "emergency" to "incident")
        /**
         * Передача между службами. Просьбу и спор решают в списке передач на главном экране: саму заявку
         * принимающая служба до согласия не видит, поэтому карточку не открываем.
         */
        private val HANDOVER_DECISIONS = setOf("transfer_request", "transfer_dispute")
        private val HANDOVER_CHANNELS = mapOf("transfer_request" to StaffPushChannel.TRANSFER, "transfer_dispute" to StaffPushChannel.TRANSFER,
            "handover_moved" to StaffPushChannel.TRANSFER, "handover_kept" to StaffPushChannel.TRANSFER, "handover_emergency" to StaffPushChannel.INCIDENT)
        private val CORE_SCREENS = mapOf("task" to "application", "devices" to "home")

        /** null — сообщение не от Core или повреждено: такое не показываем. */
        fun parse(data: Map<String, String>): StaffPushMessage? {
            val rawType = data["type"]?.trim().orEmpty()
            if (!Regex("^[a-z_]{2,40}$").matches(rawType)) return null
            val type = CORE_TYPES[rawType] ?: rawType
            val applicationId = (data["applicationId"] ?: data["number"])?.toLongOrNull()?.takeIf { it > 0 }
            val channelId = data["channel"]?.let { CORE_TYPES[it] ?: it }
            val screen = if (rawType in HANDOVER_DECISIONS) "home" else data["screen"]?.let { CORE_SCREENS[it] ?: it }
            return StaffPushMessage(
                type = type,
                // Сервер может направить вид в общий канал (сообщение из чата → «Ответы жителей»); неизвестный канал — по виду.
                channel = StaffPushChannel.entries.firstOrNull { it.id == channelId && it != StaffPushChannel.OTHER } ?: HANDOVER_CHANNELS[type] ?: StaffPushChannel.forType(type),
                screen = screen?.takeIf { it in SCREENS } ?: if (applicationId != null) "application" else "home",
                title = clean(data["title"], 120).ifBlank { "Urbelyx Про" },
                body = clean(data["body"], 200),
                lockText = clean(data["lockText"], 80).ifBlank { "Новое рабочее событие" },
                applicationId = applicationId,
                publicNumber = clean(data["publicNumber"], 32),
                requestId = data["requestId"]?.takeIf { REQUEST_ID.matches(it) }.orEmpty(),
                sessionKind = data["sessionKind"]?.takeIf { it == "staff" || it == "worker" }.orEmpty(),
            )
        }

        private fun clean(value: String?, max: Int) = value.orEmpty().replace(Regex("[\\u0000-\\u001f\\u007f]"), " ").trim().take(max)
    }
}
