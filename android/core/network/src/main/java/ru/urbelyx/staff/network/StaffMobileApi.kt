package ru.urbelyx.staff.network

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class StaffMobileSession(
    val token: String,
    val id: Long,
    val login: String,
    val displayName: String,
    val capabilities: Set<String>,
    val departmentIds: List<Long>,
    /** Разделы модулей Core, на которые у сотрудника есть права (`GET /me` → `modules`). Неизвестные id приложение пропускает. */
    val modules: List<StaffModule> = emptyList(),
) {
    fun hasModule(id: String): Boolean = modules.any { it.id == id }
}

/**
 * Раздел модуля из `GET /me`. Если сервер прислал пункт меню (`title`), раздел появляется в меню приложения.
 * `screen == "view"` — раздел рисуется универсальным экраном по описанию с сервера, без новой версии приложения.
 */
data class StaffModule(
    val id: String, val version: Int, val capabilities: Set<String>,
    val title: String? = null, val icon: String = "list", val order: Int = 500, val screen: String = "native",
) {
    val isServerView: Boolean get() = screen == "view" && !title.isNullOrBlank()
}

/** Универсальный экран раздела (`GET /<id>/view`): список с поиском, отборами и страницами. Формат — Core docs/android-staff-mobile-api.md. */
data class SectionBadge(val text: String, val tone: String)
data class SectionFilter(val id: String, val label: String)
data class SectionItem(val id: String, val title: String, val subtitle: String?, val lines: List<String>, val badge: SectionBadge?)
data class SectionPage(
    val title: String, val searchPlaceholder: String?, val filters: List<SectionFilter>, val filter: String, val summary: String?,
    val items: List<SectionItem>, val total: Int, val nextOffset: Int?, val emptyText: String,
)
data class SectionField(val label: String, val value: String)
data class SectionDetail(val title: String, val subtitle: String?, val badge: SectionBadge?, val fields: List<SectionField>)

/**
 * Подсказка ИИ-инженера «Да/Нет» (Core docs/ai-suggestions.md). Формат один для всех видов: текст и две кнопки.
 * «Да» выполняет Core, и только если заявка не изменилась с момента подсказки.
 */
data class AiSuggestion(
    val id: Long, val applicationId: Long, val applicationNumber: String, val kind: String,
    val title: String, val text: String, val acceptLabel: String, val rejectLabel: String,
)

data class StaffDepartment(val id: Long, val name: String)
data class StaffAssignee(
    val id: Long, val name: String, val departmentId: Long, val available: Boolean, val availabilityLabel: String,
    /** available | busy | leave | sick | travel | offline — тот же workerState, что в модуле workers (Core #363); null у старого Core. */
    val state: String? = null,
    /** Готовая подпись сервера: «Свободен», «Занят: 3 в работе», «В отпуске до 25.11». */
    val statusLabel: String? = null,
    /** Последний день записи календаря, YYYY-MM-DD; null — без срока. */
    val statusUntil: String? = null,
    /** Можно ли назначить (считает сервер); null у старого Core — тогда решает available. */
    val assignable: Boolean? = null,
    val notAssignableReason: String? = null,
) {
    /** Можно ли назначить без подтверждения: признак сервера, у старого Core — available. */
    val canAssign: Boolean get() = assignable ?: available

    /** Подпись для выбора: причина недоступности или подпись состояния; у старого Core — availabilityLabel. */
    val stateText: String get() = (if (canAssign) statusLabel else notAssignableReason ?: statusLabel)?.takeIf { it.isNotBlank() }
        ?: availabilityLabel.ifBlank { if (canAssign) "Доступен" else "Сейчас недоступен" }
}
data class ForemanApplication(
    val id: Long, val publicNumber: String, val status: String, val priority: String, val topic: String,
    val address: String, val description: String, val createdAt: String, val updatedAt: String,
    val dueAt: String, val departmentId: Long?, val departmentName: String,
    val assigneeUserId: Long?, val assigneeName: String, val completionReportState: String,
    /** Метка реестра СТЭК в карточке («должник», «свет отключён»): без сумм и ФИО. Есть только в карточке, не в очереди. */
    val debtMark: StaffDebtMark? = null,
    /** `manual_exception` — закрыта без отчёта. */
    val closureType: String? = null,
    /** У заявки есть чат жителя, куда можно ответить (сам адрес чата сервер не отдаёт). */
    val residentReachable: Boolean = false,
)
data class StaffDebtMark(val debtor: Boolean, val powerOff: Boolean, val text: String)
data class StaffHistoryEvent(val eventType: String, val label: String, val createdAt: String, val staffName: String?, val note: String? = null)
data class StaffReportAttachment(val id: Long, val createdAt: String, val width: Int, val height: Int, val bytes: Long, val hasThumbnail: Boolean)
data class StaffCompletionReport(
    val id: Long, val result: String, val state: String, val reportedAt: String, val workerName: String,
    val reviewedAt: String?, val reviewerName: String?, val reviewNote: String?, val attachments: List<StaffReportAttachment>,
)

class StaffMobileApi(
    private val baseUrl: String,
    private val appVersionName: String = "0.0.0",
    private val onAppUpdate: ((StaffAppUpdate) -> Unit)? = null,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val root = baseUrl.trim().trimEnd('/').also {
        require(it.startsWith("https://", ignoreCase = true)) { "Адрес API должен начинаться с https://" }
    }

    fun login(login: String, password: String, totp: String, deviceLabel: String = "Urbelyx Staff Android"): StaffMobileSession {
        val json = request("POST", "/auth/login", body = JSONObject()
            .put("login", login).put("password", password).put("totp", totp).put("deviceLabel", deviceLabel))
        return json.toSession()
    }

    fun me(token: String): StaffMobileSession = request("GET", "/me", token = token).toSession(token)

    // --- Раздел «Исполнители» (модуль `workers`, Core docs/staff-mobile-workers.md). ---

    fun workers(token: String, departmentId: Long? = null): List<StaffWorker> =
        request("GET", "/workers" + (departmentId?.let { "?departmentId=$it" } ?: ""), token = token).optJSONArray("items").objects().map { it.toStaffWorker() }

    fun worker(token: String, id: Long): StaffWorkerCard = request("GET", "/workers/$id", token = token).let { json ->
        StaffWorkerCard(json.getJSONObject("worker").toStaffWorker(), json.optJSONArray("applications").objects().map { it.toStaffWorkerApplication() })
    }

    fun workerSpecialties(token: String): List<StaffSpecialty> =
        request("GET", "/workers/specialties", token = token).optJSONArray("items").objects().map { StaffSpecialty(it.optString("code"), it.optString("label")) }

    /** Новый код входа исполнителю своего ЖЭУ (workers.manage). Только онлайн: в офлайн-очередь не ставится, код должен быть свежим. */
    fun workerLoginCode(token: String, id: Long): StaffWorkerLoginCode = request("POST", "/workers/$id/login-code", token = token, body = JSONObject()).let { json ->
        val code = WorkerLoginCode.parse(json.optString("code")) ?: throw IllegalStateException("Сервер вернул неверный код входа")
        StaffWorkerLoginCode(code, json.optString("codeDisplay").ifBlank { "${code.take(4)} ${code.drop(4)}" }, json.optString("expiresAt"))
    }

    /** Канал max | vk: проверочное сообщение (202) — 429 too_soon не чаще раза в минуту. */
    fun testWorkerChannel(token: String, id: Long, kind: String) { request("POST", "/workers/$id/channels/$kind/test", token = token, body = JSONObject(), allowEmpty = true) }

    /**
     * Команда раздела модуля (отсутствие, передача, специальности, ручная доступность, отвязка канала) с ключом повтора.
     * Через неё же их отправляет офлайн-очередь: метод, путь и тело хранятся на телефоне до ответа сервера.
     */
    fun command(token: String, method: String, path: String, body: JSONObject?, idempotencyKey: String): JSONObject {
        require(method in setOf("POST", "PUT", "DELETE") && path.startsWith("/")) { "Unsupported staff command" }
        return request(method, path, token = token, body = body, idempotencyKey = idempotencyKey)
    }

    /** Открытые подсказки ИИ по заявкам подразделений сотрудника (модуль `ai`). */
    fun aiSuggestions(token: String): List<AiSuggestion> = request("GET", "/ai/suggestions", token = token).toSuggestions()

    fun aiApplicationSuggestions(token: String, applicationId: Long): List<AiSuggestion> =
        request("GET", "/ai/applications/$applicationId/suggestions", token = token).toSuggestions()

    /** Ответ «Да» / «Нет». Возвращает accepted | rejected | outdated; 409 — уже решено кем-то другим. */
    fun decideAiSuggestion(token: String, suggestionId: Long, accept: Boolean): String = request(
        "POST", "/ai/suggestions/$suggestionId/decision", token = token, body = JSONObject().put("decision", if (accept) "accept" else "reject"),
    ).optString("status")

    private fun JSONObject.toSuggestions(): List<AiSuggestion> = optJSONArray("items")?.let { rows ->
        (0 until rows.length()).mapNotNull { index -> rows.optJSONObject(index)?.let { row ->
            val text = row.optString("text")
            if (text.isBlank()) null else AiSuggestion(
                id = row.optLong("id"), applicationId = row.optLong("applicationId"), applicationNumber = row.optString("applicationNumber"),
                kind = row.optString("kind"), title = row.optString("title").ifBlank { "Подсказка ИИ-инженера" }, text = text,
                acceptLabel = row.optString("acceptLabel").ifBlank { "Да" }, rejectLabel = row.optString("rejectLabel").ifBlank { "Нет" },
            )
        } }
    }.orEmpty()
    fun logout(token: String) { request("POST", "/auth/logout", token = token, allowEmpty = true) }

    /** Привязать токен push (FCM / RuStore) к текущей сессии (Core docs/staff-push.md). true — сервер сейчас отправляет push. */
    fun registerPushDevice(token: String, provider: String, deviceToken: String): Boolean {
        require(provider == "fcm" || provider == "rustore") { "Неизвестный поставщик push" }
        return request("PUT", "/push/device", token = token, body = JSONObject().put("provider", provider).put("token", deviceToken)).optBoolean("delivery", false)
    }

    /** Убрать токены push этой сессии (перед выходом). */
    fun unregisterPushDevice(token: String) { request("DELETE", "/push/device", token = token, allowEmpty = true) }

    fun departments(token: String): List<StaffDepartment> = request("GET", "/departments", token = token)
        .getJSONArray("departments").let { rows -> (0 until rows.length()).map { rows.getJSONObject(it).let { row -> StaffDepartment(row.getLong("id"), row.optString("name")) } } }

    fun queue(token: String, departmentId: Long, filter: String = "active"): List<ForemanApplication> = request("GET", "/queue?departmentId=$departmentId&filter=$filter", token = token)
        .getJSONArray("items").let { rows -> (0 until rows.length()).map { rows.getJSONObject(it).toApplication() } }

    fun application(token: String, id: Long): ForemanApplication = request("GET", "/applications/$id", token = token)
        .getJSONObject("application").toApplication()

    fun history(token: String, applicationId: Long): List<StaffHistoryEvent> = request("GET", "/applications/$applicationId/history", token = token)
        .getJSONArray("items").let { rows -> (0 until rows.length()).map { rows.getJSONObject(it).let { row ->
            StaffHistoryEvent(row.optString("eventType"), row.optString("label"), row.optString("createdAt"), row.optString("staffName").takeUnless { it.isBlank() || it == "null" }, row.optString("note").takeUnless { it.isBlank() || it == "null" })
        } } }

    fun completionReports(token: String, applicationId: Long): List<StaffCompletionReport> = request("GET", "/applications/$applicationId/completion-reports", token = token)
        .getJSONArray("items").let { rows -> (0 until rows.length()).map { rows.getJSONObject(it).let { row ->
            val files = row.optJSONArray("attachments")
            StaffCompletionReport(row.getLong("id"), row.optString("result"), row.optString("state"), row.optString("reportedAt"), row.optString("workerName"),
                row.optString("reviewedAt").takeUnless { it.isBlank() || it == "null" }, row.optString("reviewerName").takeUnless { it.isBlank() || it == "null" },
                row.optString("reviewNote").takeUnless { it.isBlank() || it == "null" }, files?.let { items -> (0 until items.length()).map { index -> items.getJSONObject(index).let { file ->
                    StaffReportAttachment(file.getLong("id"), file.optString("createdAt"), file.optInt("width"), file.optInt("height"), file.optLong("bytes"), file.optBoolean("hasThumbnail"))
                } } } ?: emptyList())
        } } }

    fun attachment(token: String, applicationId: Long, attachmentId: Long, thumbnail: Boolean = true): ByteArray = requestBytes(
        "GET", "/applications/$applicationId/attachments/$attachmentId/${if (thumbnail) "thumbnail" else "preview"}", token,
    )

    fun reviewCompletion(token: String, applicationId: Long, reportId: Long, decision: String, note: String, operationId: String): ForemanApplication =
        request("POST", "/applications/$applicationId/completion-review", token = token,
            body = JSONObject().put("reportId", reportId).put("decision", decision).put("note", note), idempotencyKey = operationId)
            .getJSONObject("application").toApplication()

    fun assignees(token: String, departmentId: Long): List<StaffAssignee> = request("GET", "/departments/$departmentId/assignees", token = token)
        .getJSONArray("assignees").let { rows -> (0 until rows.length()).map { rows.getJSONObject(it).let { row ->
            StaffAssignee(row.getLong("id"), row.optString("name"), row.getLong("departmentId"), row.optBoolean("available"), row.optString("availabilityLabel"),
                state = row.text("state"), statusLabel = row.text("statusLabel"), statusUntil = row.text("statusUntil"),
                assignable = if (row.has("assignable") && !row.isNull("assignable")) row.optBoolean("assignable") else null,
                notAssignableReason = row.text("notAssignableReason"))
        } } }

    fun assign(token: String, applicationId: Long, assigneeUserId: Long, operationId: String): ForemanApplication = request(
        "POST", "/applications/$applicationId/assignment", token = token,
        body = JSONObject().put("assigneeUserId", assigneeUserId), idempotencyKey = operationId,
    ).getJSONObject("application").toApplication()

    /** «Закрыть без отчёта»: причина от 20 символов; тот же ключ операции при повторе не закрывает второй раз. */
    fun closeWithoutReport(token: String, applicationId: Long, reason: String, operationId: String): ForemanApplication = request(
        "POST", "/applications/$applicationId/close-exception", token = token, body = JSONObject().put("reason", reason), idempotencyKey = operationId,
    ).getJSONObject("application").toApplication()

    /** «Ответить жителю»: текст ставится в очередь доставки чата жителя. Ключ операции — UUID v4; повтор не создаёт второе сообщение. */
    fun replyToResident(token: String, applicationId: Long, text: String, operationId: String): Boolean = request(
        "POST", "/applications/$applicationId/resident-reply", token = token, body = JSONObject().put("text", text), idempotencyKey = operationId,
    ).optBoolean("replayed", false)

    /** Список универсального раздела. id раздела приходит с сервера и проверяется, прежде чем попасть в путь. */
    fun sectionView(token: String, sectionId: String, query: String = "", filter: String = "", offset: Int = 0): SectionPage {
        val params = buildList {
            if (query.isNotBlank()) add("q=" + java.net.URLEncoder.encode(query.trim(), "UTF-8"))
            if (filter.isNotBlank()) add("filter=" + java.net.URLEncoder.encode(filter, "UTF-8"))
            if (offset > 0) add("offset=$offset")
        }.joinToString("&")
        return request("GET", "/${sectionPath(sectionId)}/view" + if (params.isEmpty()) "" else "?$params", token = token).toSectionPage()
    }

    fun sectionItem(token: String, sectionId: String, itemId: String): SectionDetail {
        require(SECTION_ITEM_ID.matches(itemId)) { "Неверный номер записи" }
        return request("GET", "/${sectionPath(sectionId)}/view/items/$itemId", token = token).toSectionDetail()
    }

    private fun sectionPath(sectionId: String): String = sectionId.also { require(SECTION_ID.matches(it)) { "Неверный раздел" } }

    private fun JSONObject.toSectionPage(): SectionPage = SectionPage(
        title = text("title") ?: "",
        searchPlaceholder = optJSONObject("search")?.let { it.text("placeholder") ?: "Поиск" },
        filters = optJSONArray("filters")?.let { array -> (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { item ->
            val id = item.text("id"); val label = item.text("label")
            if (id != null && label != null) SectionFilter(id, label) else null
        } } } ?: emptyList(),
        filter = text("filter").orEmpty(),
        summary = text("summary"),
        items = optJSONArray("items")?.let { array -> (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { item ->
            val id = item.text("id") ?: return@let null
            SectionItem(id, item.text("title") ?: "—", item.text("subtitle"),
                item.optJSONArray("lines")?.let { lines -> (0 until lines.length()).mapNotNull { lines.optString(it).takeIf { line -> line.isNotBlank() && line != "null" } } } ?: emptyList(),
                item.optJSONObject("badge")?.toSectionBadge())
        } } } ?: emptyList(),
        total = optInt("total", 0),
        nextOffset = if (has("nextOffset") && !isNull("nextOffset")) optInt("nextOffset") else null,
        emptyText = text("emptyText") ?: "Здесь пока пусто.",
    )

    private fun JSONObject.toSectionDetail(): SectionDetail = SectionDetail(
        title = text("title") ?: "—", subtitle = text("subtitle"), badge = optJSONObject("badge")?.toSectionBadge(),
        fields = optJSONArray("fields")?.let { array -> (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { field ->
            val label = field.text("label"); val value = field.text("value")
            if (label != null && value != null) SectionField(label, value) else null
        } } } ?: emptyList(),
    )

    private fun JSONObject.toSectionBadge(): SectionBadge? = text("text")?.let { SectionBadge(it, text("tone") ?: "neutral") }

    private fun request(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
        idempotencyKey: String? = null,
        allowEmpty: Boolean = false,
    ): JSONObject {
        val connection = openConnection(URL("$root/api/staff-mobile/v1$path"))
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-store")
            connection.setRequestProperty("X-Staff-App-Version", appVersionName)
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            idempotencyKey?.let { connection.setRequestProperty("Idempotency-Key", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            if (allowEmpty && status in 200..299) return JSONObject()
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val content = stream?.use { input ->
                val output = ByteArrayOutputStream()
                input.copyTo(output)
                output.toString(Charsets.UTF_8.name())
            }.orEmpty()
            val responseJson = runCatching { JSONObject(content) }.getOrNull()
            StaffAppUpdate.from(responseJson ?: JSONObject(), mandatory = status == 426)?.let { onAppUpdate?.invoke(it) }
            if (status !in 200..299) {
                val message = runCatching { responseJson?.getJSONObject("error")?.getString("message") }.getOrNull()
                throw WorkerApiException(status, message ?: "Ошибка сервера ($status)")
            }
            return responseJson ?: JSONObject()
        } finally { connection.disconnect() }
    }

    private fun requestBytes(method: String, path: String, token: String): ByteArray {
        val connection = openConnection(URL("$root/api/staff-mobile/v1$path"))
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept", "image/*")
            connection.setRequestProperty("Cache-Control", "no-store")
            connection.setRequestProperty("X-Staff-App-Version", appVersionName)
            connection.setRequestProperty("Authorization", "Bearer $token")
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            if (status !in 200..299) {
                val responseJson = runCatching { JSONObject(bytes.toString(Charsets.UTF_8)) }.getOrNull()
                StaffAppUpdate.from(responseJson ?: JSONObject(), mandatory = status == 426)?.let { onAppUpdate?.invoke(it) }
                val message = runCatching { responseJson?.getJSONObject("error")?.getString("message") }.getOrNull()
                throw WorkerApiException(status, message ?: "Ошибка сервера ($status)")
            }
            return bytes
        } finally { connection.disconnect() }
    }

    private fun JSONObject.toSession(tokenOverride: String? = null): StaffMobileSession {
        val user = optJSONObject("user") ?: JSONObject()
        val ids = optJSONArray("departmentIds")
        val caps = optJSONArray("capabilities")
        return StaffMobileSession(
            token = tokenOverride ?: getString("accessToken"),
            id = user.optLong("id"), login = user.optString("login"), displayName = user.optString("displayName"),
            capabilities = caps?.let { array -> (0 until array.length()).map { array.getString(it) }.toSet() } ?: emptySet(),
            departmentIds = ids?.let { array -> (0 until array.length()).map { array.getLong(it) } } ?: emptyList(),
            modules = optJSONArray("modules")?.let { array -> (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { module ->
                val moduleCaps = module.optJSONArray("capabilities")
                StaffModule(module.optString("id"), module.optInt("version", 1),
                    moduleCaps?.let { list -> (0 until list.length()).map { list.getString(it) }.toSet() } ?: emptySet(),
                    title = module.text("title"), icon = module.text("icon") ?: "list", order = module.optInt("order", 500), screen = module.text("screen") ?: "native")
            } }.filter { it.id.isNotBlank() } } ?: emptyList(),
        )
    }

    private fun JSONObject.toApplication() = ForemanApplication(
        id = getLong("id"), publicNumber = optString("publicNumber"), status = optString("status"), priority = optString("priority"),
        topic = optString("topic"), address = optString("address"), description = optString("description"),
        createdAt = optString("createdAt").takeUnless { it == "null" }.orEmpty(),
        updatedAt = optString("updatedAt").takeUnless { it == "null" }.orEmpty(),
        dueAt = optString("dueAt").takeUnless { it == "null" }.orEmpty(),
        departmentId = if (isNull("departmentId")) null else optLong("departmentId"), departmentName = optString("departmentName"),
        assigneeUserId = if (isNull("assigneeUserId")) null else optLong("assigneeUserId"), assigneeName = optString("assigneeName"),
        completionReportState = optString("completionReportState"),
        closureType = text("closureType"),
        residentReachable = optBoolean("residentReachable", false),
        debtMark = optJSONObject("debtMark")?.let { mark ->
            mark.optString("text").takeIf { it.isNotBlank() && it != "null" }?.let { StaffDebtMark(mark.optBoolean("debtor"), mark.optBoolean("powerOff"), it) }
        },
    )
}

private val SECTION_ID = Regex("^[a-z][a-z0-9-]{1,31}$")
private val SECTION_ITEM_ID = Regex("^[A-Za-z0-9_.:-]{1,64}$")

private fun JSONObject.text(name: String): String? = if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotBlank() && it != "null" }
