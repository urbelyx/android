package ru.urbelyx.staff.push

import ru.urbelyx.staff.brand.Brand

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
    /** Сигнал ядра (modules/signals): его принимают, а пока не приняли — повторяют. */
    val signalId: String = "",
    val sentAt: String = "",
    /** Когда ядро позвало человека: то же время, что в списке сигналов. У повтора — новое. */
    val calledAt: String = "",
) {
    val isSessionRevoked: Boolean get() = type == TYPE_SESSION_REVOKED

    /** Предложение снято: уведомление убрать, самим ничего не показывать. */
    val isOfferClosed: Boolean get() = type == TYPE_OFFER_CLOSED

    /**
     * Ключ того же события в фоновой проверке раз в 15 минут (NewWorkNotifications.kt): по нему опрос не звонит второй раз,
     * и оба пути используют один id уведомления — новое заменяет старое, а не дублирует.
     */
    val pollingKey: String? get() {
        val id = applicationId ?: return null
        return when (type) {
            "assigned", "power_job" -> "assigned:$id"
            "report_returned" -> "returned:$id"
            // Сигналы «никто не принял» и «назначьте исполнителя» — о той же заявке без исполнителя.
            "unassigned", "not_accepted", "needs_manual" -> "unassigned:$id"
            "offer" -> "offer:$id"
            "report_review" -> "review:$id"
            else -> null
        }
    }

    /**
     * Вызов по сигналу: тот же ключ у фоновой проверки, повтор того же сигнала — новый ключ. Ядро без `calledAt` называет
     * только время отправки, тогда проверка может позвонить о том же ещё раз.
     */
    val signalKey: String? get() = signalId.takeIf { it.isNotEmpty() }?.let { id ->
        (ru.urbelyx.staff.network.signalMillis(calledAt) ?: ru.urbelyx.staff.network.signalMillis(sentAt))?.let { ru.urbelyx.staff.network.StaffSignal.alertKeyOf(id, it) }
    }

    /** Что фоновая проверка уже не должна показывать. */
    val deliveredKeys: List<String> get() = listOfNotNull(pollingKey, signalKey)

    /** Стабильный id уведомления: одно событие по одной заявке — одна строка в шторке. Повтор сигнала заменяет прежнюю строку и звонит снова. */
    val notificationKey: String get() = signalId.takeIf { it.isNotEmpty() }?.let { "signal:$it" } ?: pollingKey ?: listOf(type, applicationId?.toString().orEmpty(), requestId).joinToString(":")

    companion object {
        const val TYPE_SESSION_REVOKED = "session_revoked"
        const val TYPE_OFFER = "offer"
        const val TYPE_OFFER_CLOSED = "offer_closed"
        private val SCREENS = setOf("application", "resident_chat", "home", "none", "login_request", "offers", "report")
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
        /** Просьба и спор — сигналы, их канал («Просрочки и назначения») называет ядро; здесь только сообщения об итоге. */
        private val HANDOVER_CHANNELS = mapOf("handover_moved" to StaffPushChannel.TRANSFER, "handover_kept" to StaffPushChannel.TRANSFER, "handover_emergency" to StaffPushChannel.INCIDENT)
        /** Запись исполнителя к заявке (видит диспетчер): открывает заявку, звонить ради неё незачем. Пришёл день отложенной заявки — работа снова ваша, как новая. */
        private val NOTE_CHANNELS = mapOf("task_note" to StaffPushChannel.REPORT_REVIEW, "wait_over" to StaffPushChannel.ASSIGNED,
            // Тот же день, а исполнителя нет: руководителю, заявке нужен другой человек.
            "wait_over_away" to StaffPushChannel.ESCALATED)
        /** Отчёты с телефона — в готовых каналах: новый канал человеку пришлось бы настраивать заново. */
        private val REPORT_CHANNELS = mapOf("report_arrived" to "report_review", "report_review" to "report_review", "report_accepted" to "report_review",
            "report_rejected" to "report_returned", "report_closed" to "assigned", "report_confirm" to "report_returned", "report_review_late" to "report_review")
        private val CORE_SCREENS = mapOf("task" to "application", "devices" to "home")

        /** null — сообщение не от Core или повреждено: такое не показываем. */
        fun parse(data: Map<String, String>): StaffPushMessage? {
            val rawType = data["type"]?.trim().orEmpty()
            if (!Regex("^[a-z_]{2,40}$").matches(rawType)) return null
            // «report_review» ядра — отчёт, отложенный до решения, а не заявка на проверке (её ядро зовёт «review»):
            // без другого имени второе уведомление молча заменило бы первое.
            val coreReport = data["screen"] == "report"
            val type = CORE_TYPES[rawType] ?: if (coreReport && rawType == "report_review") "report_waiting" else rawType
            val applicationId = (data["applicationId"] ?: data["number"])?.toLongOrNull()?.takeIf { it > 0 }
            val channelId = if (coreReport) REPORT_CHANNELS[rawType] else data["channel"]?.let { CORE_TYPES[it] ?: it }
            val screen = if (rawType in HANDOVER_DECISIONS) "home" else data["screen"]?.let { CORE_SCREENS[it] ?: it }
            return StaffPushMessage(
                type = type,
                // Сервер может направить вид в общий канал (сообщение из чата → «Ответы жителей»); неизвестный канал — по виду.
                channel = StaffPushChannel.entries.firstOrNull { it.id == channelId && it != StaffPushChannel.OTHER } ?: HANDOVER_CHANNELS[type] ?: NOTE_CHANNELS[type] ?: StaffPushChannel.forType(type),
                screen = screen?.takeIf { it in SCREENS } ?: if (applicationId != null) "application" else "home",
                title = clean(data["title"], 120).ifBlank { Brand.NAME },
                body = clean(data["body"], 200),
                lockText = clean(data["lockText"], 80).ifBlank { "Новое рабочее событие" },
                applicationId = applicationId,
                publicNumber = clean(data["publicNumber"], 32),
                requestId = (if (coreReport) data["reportId"] else data["requestId"])?.takeIf { REQUEST_ID.matches(it) }.orEmpty(),
                sessionKind = data["sessionKind"]?.takeIf { it == "staff" || it == "worker" }.orEmpty(),
                signalId = data["signalId"]?.takeIf { REQUEST_ID.matches(it) }.orEmpty(),
                sentAt = data["sentAt"].orEmpty().take(40),
                calledAt = data["calledAt"].orEmpty().take(40),
            )
        }

        private fun clean(value: String?, max: Int) = value.orEmpty().replace(Regex("[\\u0000-\\u001f\\u007f]"), " ").trim().take(max)
    }
}
