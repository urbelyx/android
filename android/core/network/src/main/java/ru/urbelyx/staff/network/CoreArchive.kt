package ru.urbelyx.staff.network

import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/**
 * Раздел «Архив» старого приложения (универсальный экран по описанию, application-archive/mobile.js) поверх ядра:
 * закрытые и отменённые задачи `GET /tasks?status=closed&status=cancelled`, видимость — охват tasks.view сотрудника.
 * «Тихие» задачи из прошлого ядро по умолчанию не отдаёт, их в архиве нет. Только чтение, ФИО и телефон жителя не показываем.
 * Ядро листает метками продолжения, экран — смещением: метки запоминаем по смещению.
 */
internal class CoreArchive(private val http: CoreHttp, private val tasks: CoreTasks) {
    private val talk = CoreResidentTalk(http, tasks)

    fun page(token: String, query: String, offset: Int): SectionPage {
        val q = query.trim().take(100)
        val cursor = if (offset > 0) cursors[cursorKey(token, q, offset)] ?: return page(token, q, 0) else null
        val params = buildList {
            add("status" to "closed"); add("status" to "cancelled")
            add("limit" to PAGE.toString())
            if (q.isNotBlank()) add("q" to q)
            cursor?.let { add("cursor" to it) }
        }.joinToString("&") { (k, v) -> "$k=${CoreHttp.q(v)}" }
        val json = http.json("GET", "/tasks?$params", token)
        val rows = json.optJSONArray("items").objects().onEach { CoreIds.remember(it) }
        val total = json.optInt("total", rows.size)
        val next = json.coreText("nextCursor")?.let { nextCursor ->
            if (cursors.size > 500) cursors.clear()
            (offset + rows.size).also { cursors[cursorKey(token, q, it)] = nextCursor }
        }
        return SectionPage(
            title = "Архив", searchPlaceholder = "Номер, адрес или тема", filters = emptyList(), filter = "",
            summary = "В архиве: $total", items = rows.map(::item), total = total, nextOffset = next,
            emptyText = "В архиве ваших служб ничего не найдено.",
        )
    }

    fun detail(token: String, itemId: String): SectionDetail {
        val number = itemId.toLongOrNull()?.takeIf { it > 0 } ?: throw WorkerApiException(404, "Заявка не найдена.", "not_found")
        val task = tasks.get(token, number)
        if (task.optString("status") !in setOf("closed", "cancelled")) throw WorkerApiException(404, "Заявки нет в архиве.", "not_found")
        return SectionDetail(
            title = "№${task.optLong("number")}", subtitle = CoreTasks.topic(task), badge = badge(task),
            fields = listOfNotNull(
                SectionField("Адрес", CoreTasks.address(task)),
                SectionField("Описание", CoreTasks.description(task)),
                task.coreText("serviceName")?.let { SectionField("Служба", it) },
                task.coreText("assigneeName")?.let { SectionField("Исполнитель", it) },
                task.optJSONObject("referral")?.coreText("partnerTitle")?.let { SectionField("Организация", it) },
                task.optJSONObject("referral")?.coreText("acceptedBy")?.let { SectionField("Кто принял", it) },
                task.coreText("resultNote")?.let { SectionField(if (CoreTasks.answer(task).isBlank()) "Отчёт" else "Что ответили жителю", it) },
                repliesInChat(token, task, number).ifBlank { null }?.let { SectionField("Ответы жителю в чате", it) },
                task.coreText("cancelReason")?.let { SectionField("Причина отмены", it) },
                (task.coreText("receivedAt") ?: task.coreText("createdAt"))?.let { SectionField("Создана", sibay(it)) },
                task.coreText("closedAt")?.let { SectionField(if (task.optString("status") == "cancelled") "Отменена" else "Закрыта", sibay(it)) },
            ).filter { it.value.isNotBlank() },
        )
    }

    /** Ответы сотрудников в чат жителя. Чат — дополнение: нет права или связи с ним, архив показывает остальное. */
    private fun repliesInChat(token: String, task: JSONObject, number: Long): String {
        if (task.optJSONObject("source")?.optString("kind") != "messenger") return ""
        val messages = runCatching { talk.load(token, number) }.getOrNull()?.messages.orEmpty()
        return messages.filter { !it.fromResident && it.text.isNotBlank() }.joinToString("\n") { "${sibay(it.createdAt)}: ${it.text}" }
    }

    private fun item(task: JSONObject) = SectionItem(
        id = task.optLong("number").toString(),
        title = "№${task.optLong("number")} · ${taskGist(CoreTasks.topic(task), CoreTasks.description(task))}",
        subtitle = CoreTasks.address(task).ifBlank { null },
        lines = listOfNotNull(
            listOfNotNull(task.coreText("serviceName"), task.coreText("assigneeName")).joinToString(" · ").ifBlank { null },
            task.coreText("closedAt")?.let { "Закрыта ${sibay(it)}" },
        ),
        badge = badge(task),
    )

    companion object {
        const val ID = "archive"
        private const val PAGE = 50
        private val cursors = ConcurrentHashMap<String, String>()
        private fun cursorKey(token: String, q: String, offset: Int) = "${token.hashCode()}|$q|$offset"

        internal fun badge(task: JSONObject): SectionBadge = when {
            task.optString("status") == "cancelled" -> SectionBadge("Отменена", "neutral")
            // Дом другой организации: ремонта с нашей стороны не было, это два отдельных результата.
            task.coreText("resolution") == "contacts_given" -> SectionBadge("Предоставлены контакты", "neutral")
            task.coreText("resolution") == "passed_to_partner" -> SectionBadge("Передано другой организации", "neutral")
            task.coreText("resolution") != null -> SectionBadge("Закрыта без выезда", "warning")
            else -> SectionBadge("Закрыта", "neutral")
        }

        private val SIBAY = ZoneId.of("Asia/Yekaterinburg")
        private val FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
        internal fun sibay(iso: String): String = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(SIBAY).format(FORMAT) }.getOrDefault(iso)
    }
}
