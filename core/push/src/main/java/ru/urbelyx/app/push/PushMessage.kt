package ru.urbelyx.app.push

/**
 * Уведомление ядра (server, модуль push, service/kinds.ts): только data, все значения — строки.
 * В нём только номер задачи и вид работ: ни адреса, ни телефона, ни текста жителя.
 * [lockText] — единственное, что видно на заблокированном экране.
 */
data class PushMessage(
    val type: String,
    val channel: PushChannel,
    val title: String,
    val body: String,
    val lockText: String,
    val taskId: String?,
    val number: String,
    /** Для login_request — какой вход в панель подтвердить. */
    val requestId: String? = null,
) {
    /** Одна задача и один вид события — одна строка в шторке: повтор заменяет, а не копится. */
    val notificationKey: String get() = "$type:${taskId ?: requestId ?: number}"

    companion object {
        private val TYPE = Regex("^[a-z_]{2,40}$")
        private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        private val NUMBER = Regex("^[0-9]{1,12}$")

        /** null — сообщение не от ядра или повреждено: такое не показываем. */
        fun parse(data: Map<String, String>): PushMessage? {
            val type = data["type"]?.trim().orEmpty()
            if (!TYPE.matches(type)) return null
            val taskId = data["taskId"]?.trim()?.takeIf { UUID.matches(it) }
            val number = data["number"]?.trim()?.takeIf { NUMBER.matches(it) }.orEmpty()
            val channel = PushChannel.byId(data["channel"]) ?: PushChannel.byId(type) ?: PushChannel.OTHER
            return PushMessage(
                type = type,
                channel = channel,
                title = clean(data["title"], 120).ifBlank { if (number.isNotEmpty()) "Заявка №$number" else "Urbelyx" },
                body = clean(data["body"], 200),
                lockText = clean(data["lockText"], 80).ifBlank { "Новое рабочее событие" },
                taskId = taskId,
                number = number,
                requestId = data["requestId"]?.trim()?.takeIf { UUID.matches(it) },
            )
        }

        private fun clean(value: String?, max: Int) = value.orEmpty().replace(Regex("[\\u0000-\\u001f\\u007f]"), " ").trim().take(max)
    }
}
