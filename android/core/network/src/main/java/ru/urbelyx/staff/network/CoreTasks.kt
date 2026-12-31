package ru.urbelyx.staff.network

import org.json.JSONObject

/**
 * Задачи ядра в виде заявок, которые понимают экраны приложения. Только перевод полей и статусов,
 * своих правил нет: что можно сделать, решает ядро.
 *
 * Статусы ядра → статусы экранов: new/assigned → new (assigned после возврата → needs_clarification),
 * in_progress → in_progress, done → awaiting_review (отчёт pending), closed → closed, cancelled → cancelled.
 */
internal class CoreTasks(private val http: CoreHttp) {

    fun list(token: String, query: String): List<JSONObject> =
        http.json("GET", "/tasks$query", token).optJSONArray("items").objects().onEach { CoreIds.remember(it) }

    /** Весь список страницами: ядро отдаёт не больше [PAGE] за раз. Больше [PAGES] страниц на телефон не тянем, тогда известно, сколько всего. */
    fun listAll(token: String, query: String): Pair<List<JSONObject>, Int?> {
        val items = mutableListOf<JSONObject>()
        var cursor: String? = null
        var total = 0
        repeat(PAGES) {
            val page = http.json("GET", "/tasks$query&limit=$PAGE" + cursor?.let { "&cursor=${CoreHttp.q(it)}" }.orEmpty(), token)
            items += page.optJSONArray("items").objects().onEach { CoreIds.remember(it) }
            total = page.optInt("total")
            cursor = page.coreText("nextCursor")
            // Пока листали, заявке могли сменить срок: на двух страницах сразу она должна остаться одна.
            if (cursor == null) return items.distinctBy { it.optLong("number") } to null
        }
        return items.distinctBy { it.optLong("number") } to total
    }

    fun get(token: String, number: Long): JSONObject {
        val ref = ref(token, number)
        return http.json("GET", "/tasks/${ref.id}", token).also { CoreIds.remember(it) }
    }

    /** UUID и версия задачи по номеру: из уже полученных списков, иначе поиском по номеру. */
    fun ref(token: String, number: Long): CoreIds.TaskRef = CoreIds.task(number) ?: run {
        list(token, CoreHttp.query("q" to number.toString(), "limit" to 20))
        CoreIds.task(number) ?: throw WorkerApiException(404, "Заявка №$number не найдена.", "not_found")
    }

    /** Действие над задачей с версией, которую видел человек: если задачу уже изменили, ядро ответит 409. */
    fun act(token: String, number: Long, action: String, body: JSONObject, operationId: String?, seenVersion: Int? = null): JSONObject {
        val ref = ref(token, number)
        // Команда из очереди без сети уходит с версией, которую человек видел, а не с прочитанной перед отправкой:
        // иначе чужое изменение за это время молча перезаписалось бы.
        body.put("expectedVersion", seenVersion ?: ref.version)
        return http.json("POST", "/tasks/${ref.id}/$action", token, body, operationId).also { CoreIds.remember(it) }
    }

    /** Отложить или изменить ожидание. Опасность в пояснении ядро не откладывает: заявка вернётся без `wait`, а людей позовут. */
    fun wait(token: String, number: Long, reason: WaitReason, until: String, note: String, operationId: String, seenVersion: Int?): JSONObject =
        act(token, number, "wait", JSONObject().put("reason", reason.code).put("until", until).apply { if (note.isNotBlank()) put("note", note.trim()) }, operationId, seenVersion)

    /** Вернуть в работу раньше назначенного дня. */
    fun resume(token: String, number: Long, operationId: String, seenVersion: Int?): JSONObject {
        val ref = ref(token, number)
        return http.json("DELETE", "/tasks/${ref.id}/wait?expectedVersion=${seenVersion ?: ref.version}", token, idempotencyKey = operationId).also { CoreIds.remember(it) }
    }

    companion object {
        private const val PAGE = 200
        private const val PAGES = 5

        fun oldStatus(task: JSONObject): String = when (task.optString("status")) {
            "new" -> "new"
            "assigned" -> if (task.coreText("returnReason") != null) "needs_clarification" else "new"
            "in_progress" -> "in_progress"
            "done" -> "awaiting_review"
            "closed" -> "closed"
            "cancelled" -> "cancelled"
            else -> task.optString("status")
        }

        fun reportState(task: JSONObject): String = when (task.optString("status")) {
            "done" -> "pending"
            "closed" -> if (task.coreText("resolution") == null) "accepted" else ""
            "assigned", "in_progress" -> if (task.coreText("returnReason") != null) "returned" else ""
            else -> ""
        }

        private val OPEN = setOf("new", "assigned", "in_progress", "done")

        /**
         * Авария идёт сейчас — решает ядро, тот же признак, что в панели (`isEmergency`). Судить по `emergencyGroup` и `hazard`
         * нельзя: они остаются и после «Авария устранена». «Тихая» заявка из прошлого аварией не считается.
         */
        private fun isEmergency(task: JSONObject): Boolean = task.optString("status") in OPEN && !task.optBoolean("quiet") &&
            task.optBoolean("emergency")

        /** Срочность для экранов: сначала авария, потом поднятые выше. */
        fun priority(task: JSONObject): String = when {
            isEmergency(task) -> if (task.optBoolean("emergencyConfirmed")) StaffPriority.EMERGENCY_CONFIRMED else StaffPriority.EMERGENCY
            task.optInt("escalationLevel") > 0 -> StaffPriority.URGENT
            else -> StaffPriority.NORMAL
        }

        fun topic(task: JSONObject): String = task.coreText("workTypeTitle") ?: task.optString("title").ifBlank { "Заявка" }

        fun address(task: JSONObject): String {
            val address = task.optJSONObject("address") ?: return ""
            return listOfNotNull(address.coreText("text"), address.coreText("entrance")?.let { "подъезд $it" }, address.coreText("premise")?.let(::coreFlat))
                .joinToString(", ")
        }

        /** Заголовок ядра («вид работ: уточнение») и текст обращения — одним описанием, как в старой карточке. */
        fun description(task: JSONObject): String =
            listOfNotNull(task.coreText("title"), task.coreText("description")).distinct().joinToString("\n")

        /** Что ответили жителю, когда закрыли без выезда. У выполненной работы здесь пусто: её итог — отчёт. */
        fun answer(task: JSONObject): String =
            if (ResolveKind.entries.any { it.code == task.coreText("resolution") }) task.coreText("resultNote").orEmpty() else ""

        /** Подбор идёт сам: людей зовут, только когда он не справился. */
        private fun runningDispatch(task: JSONObject): String =
            task.optJSONObject("dispatch")?.optString("state")?.takeIf { it in setOf("queued", "offering", "waiting_shift") }.orEmpty()

        private fun fromChat(task: JSONObject) = task.optJSONObject("source")?.optString("kind") == "messenger"

        fun toWorker(task: JSONObject): WorkerApplication = WorkerApplication(
            id = task.optLong("number"),
            publicNumber = "№${task.optLong("number")}",
            topic = topic(task),
            priority = priority(task),
            status = oldStatus(task),
            address = address(task),
            description = description(task),
            dueAt = task.coreText("dueAt").orEmpty(),
            departmentName = task.coreText("serviceName").orEmpty(),
            departmentPhone = task.coreText("servicePhone").orEmpty(),
            completionReportState = reportState(task),
            completionResult = task.coreText("resultNote").orEmpty(),
            createdAt = task.coreText("receivedAt") ?: task.coreText("createdAt").orEmpty(),
            updatedAt = task.coreText("startedAt") ?: task.coreText("createdAt").orEmpty(),
            fieldWork = FieldWork.fromJson(task.optJSONObject("fieldWork")),
            completionReviewNote = task.coreText("returnReason").orEmpty(),
            residentReachable = fromChat(task),
            seenContent = seen(task),
            residentPhone = task.coreText("applicantPhone").orEmpty(),
            transferReason = task.coreText("transferReason").orEmpty(),
            wait = TaskWait.fromJson(task.optJSONObject("wait")),
            partner = task.optJSONObject("partnerWork")?.coreText("partnerTitle").orEmpty(),
        )

        /**
         * Что человек видит в заявке: уходит с отчётом, чтобы ядро само заметило изменения (TaskSeen договора).
         * `taskId` — для отправки: бывшему исполнителю ядро заявку по номеру уже не покажет.
         */
        fun seen(task: JSONObject): String {
            val address = task.optJSONObject("address")
            val content = JSONObject()
                .put("title", task.optString("title"))
                .put("workTypeId", task.coreText("workTypeId") ?: JSONObject.NULL)
                .put("workTypeTitle", task.coreText("workTypeTitle") ?: JSONObject.NULL)
                .put("address", JSONObject().put("text", address?.coreText("text").orEmpty())
                    .put("premise", address?.coreText("premise") ?: JSONObject.NULL).put("entrance", address?.coreText("entrance") ?: JSONObject.NULL))
                .put("description", task.coreText("description") ?: JSONObject.NULL)
            return JSONObject().put("taskId", task.getString("id")).put("seen", content).toString()
        }

        fun toForeman(task: JSONObject): ForemanApplication = ForemanApplication(
            id = task.optLong("number"),
            publicNumber = "№${task.optLong("number")}",
            status = oldStatus(task),
            priority = priority(task),
            topic = topic(task),
            address = address(task),
            description = description(task),
            createdAt = task.coreText("receivedAt") ?: task.coreText("createdAt").orEmpty(),
            updatedAt = task.coreText("startedAt") ?: task.coreText("createdAt").orEmpty(),
            dueAt = task.coreText("dueAt").orEmpty(),
            departmentId = task.coreText("serviceId")?.let(CoreIds::number),
            departmentName = task.coreText("serviceName").orEmpty(),
            assigneeUserId = task.coreText("assigneeId")?.let(CoreIds::number),
            assigneeName = task.coreText("assigneeName").orEmpty(),
            completionReportState = reportState(task),
            closureType = if (task.coreText("resolution") != null) "manual_exception" else null,
            residentReachable = fromChat(task),
            handover = CoreHandovers.ofApplication(task),
            dispatch = runningDispatch(task),
            residentPhone = task.coreText("applicantPhone").orEmpty(),
            transferReason = task.coreText("transferReason").orEmpty(),
            fieldWork = FieldWork.fromJson(task.optJSONObject("fieldWork")),
            version = task.optInt("version", 0).takeIf { it > 0 },
            doneAt = task.coreText("doneAt").orEmpty(),
            residentAnswer = answer(task),
            wait = TaskWait.fromJson(task.optJSONObject("wait")),
            departmentPhone = task.coreText("servicePhone").orEmpty(),
            seenContent = seen(task),
            partner = task.optJSONObject("partnerWork")?.coreText("partnerTitle").orEmpty(),
            needsWorkType = task.optString("status") == "new" && task.coreText("workTypeId") == null && task.optJSONObject("outage")?.optString("link") != "check",
        )
    }
}

/** Квартира для показа: своё «кв.» — только к номеру («7»), а «кв. 7» и «офис 2» остаются как записаны. Так же в панели и ядре. */
internal fun coreFlat(premise: String): String = premise.trim().let { if (it.firstOrNull()?.isDigit() == true) "кв. $it" else it }

internal fun JSONObject.coreText(name: String): String? =
    if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotBlank() && it != "null" }
