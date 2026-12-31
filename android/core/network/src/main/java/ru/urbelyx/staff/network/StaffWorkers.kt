package ru.urbelyx.staff.network

import org.json.JSONArray
import org.json.JSONObject

/**
 * Раздел «Исполнители» (модуль `workers` мобильного API, Core docs/staff-mobile-workers.md). Подписи состояния считает
 * сервер — тот же расчёт, что в выборе исполнителя при назначении и на экране «Сотрудники» панели.
 */
data class StaffWorker(
    val id: Long,
    val name: String,
    val phone: String?,
    val departments: List<StaffDepartment>,
    val state: String,
    val statusLabel: String,
    val statusUntil: String?,
    val assignable: Boolean,
    val notAssignableReason: String?,
    val manualAvailability: String?,
    val load: StaffWorkerLoad,
    val specialties: List<StaffSpecialty>,
    val channels: List<StaffWorkerChannel>,
    /** Доступ к приложению включён (Core `active`); отключённому код входа не выдаётся. */
    val active: Boolean = true,
    /** Заявок этот человек по правам не видит: ни нагрузки, ни «свободен» показывать нельзя. */
    val tasksHidden: Boolean = false,
)

/** [waiting] — отложенные: в [active] не входят, сейчас они человека не занимают. */
data class StaffWorkerLoad(val active: Int, val inProgress: Int, val overdue: Int, val awaitingReview: Int, val waiting: Int = 0)
data class StaffSpecialty(val code: String, val label: String)
data class StaffWorkerChannel(val kind: String, val label: String, val linked: Boolean, val enabled: Boolean, val lastDeliveredAt: String?, val lastError: String?)
data class StaffWorkerApplication(val id: Long, val publicNumber: String, val topic: String, val status: String, val dueAt: String?, val overdue: Boolean, val transferable: Boolean)
/** Отметка об отсутствии: идёт сейчас или впереди. [endsAt] — время ядра слово в слово: с ним сверяется продление. */
data class WorkerAbsence(val id: String, val kind: String, val startsAt: String, val endsAt: String, val note: String = "")
/** Полночь [day] (YYYY-MM-DD) по часам телефона, как её хранит ядро. Конец отсутствия — начало дня после последнего. Секунды нужны: без них ядро отвечает 400. */
fun coreDayStart(day: String, plusDays: Long = 0): String = java.time.LocalDate.parse(day).plusDays(plusDays)
    .atStartOfDay(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME)
/** [absences] — для того, кто ведёт график; null — не загрузились. */
data class StaffWorkerCard(val worker: StaffWorker, val applications: List<StaffWorkerApplication>, val absences: List<WorkerAbsence>? = emptyList())

/** Одноразовый код входа исполнителя (Core docs/worker-login-code.md): мастер показывает QR и цифры, действует до [expiresAt]. */
data class StaffWorkerLoginCode(val code: String, val codeDisplay: String, val expiresAt: String) {
    /** Содержимое QR, которое понимает экран «Войти по коду». */
    val qrText: String get() = WorkerLoginCode.QR_PREFIX + code
}

internal fun JSONObject.toStaffWorker(): StaffWorker = StaffWorker(
    id = getLong("id"),
    name = optString("name"),
    phone = textOrNull("phone"),
    departments = optJSONArray("departments").objects().map { StaffDepartment(it.getLong("id"), it.optString("name")) },
    state = optString("state").ifBlank { "available" },
    statusLabel = optString("statusLabel"),
    statusUntil = textOrNull("statusUntil"),
    assignable = optBoolean("assignable", true),
    notAssignableReason = textOrNull("notAssignableReason"),
    manualAvailability = textOrNull("manualAvailability"),
    load = optJSONObject("load")?.let { StaffWorkerLoad(it.optInt("active"), it.optInt("inProgress"), it.optInt("overdue"), it.optInt("awaitingReview")) }
        ?: StaffWorkerLoad(0, 0, 0, 0),
    specialties = optJSONArray("specialties").objects().map { StaffSpecialty(it.optString("code"), it.optString("label")) }.filter { it.code.isNotBlank() },
    channels = optJSONArray("channels").objects().map {
        StaffWorkerChannel(it.optString("kind"), it.optString("label"), it.optBoolean("linked"), it.optBoolean("enabled"), it.textOrNull("lastDeliveredAt"), it.textOrNull("lastError"))
    },
    active = optBoolean("active", true),
)

internal fun JSONObject.toStaffWorkerApplication() = StaffWorkerApplication(
    id = getLong("id"), publicNumber = optString("publicNumber").ifBlank { "#${getLong("id")}" }, topic = optString("topic"), status = optString("status"),
    dueAt = textOrNull("dueAt"), overdue = optBoolean("overdue"), transferable = optBoolean("transferable"),
)

internal fun JSONArray?.objects(): List<JSONObject> = this?.let { array -> (0 until array.length()).mapNotNull { array.optJSONObject(it) } }.orEmpty()

private fun JSONObject.textOrNull(name: String): String? = if (!has(name) || isNull(name)) null else optString(name).takeIf { it.isNotBlank() && it != "null" }

/** Итог передачи заявок: что передано, что пропущено и почему. */
data class StaffTransferResult(val transferred: List<Long>, val skipped: List<Pair<Long, String>>, val awaitingReview: Int) {
    fun summary(): String {
        val parts = mutableListOf<String>()
        if (transferred.isNotEmpty()) parts += "Передано заявок: ${transferred.size}"
        if (skipped.isNotEmpty()) parts += "не передано: ${skipped.size} (" + skipped.groupBy { it.second }.entries.joinToString(", ") { (reason, items) -> "${skipReason(reason)} — ${items.size}" } + ")"
        if (awaitingReview > 0) parts += "отчёт на проверке: $awaitingReview"
        return parts.joinToString("; ").ifBlank { "Передавать нечего." } + "."
    }

    companion object {
        fun skipReason(code: String): String = when (code) {
            "not_transferable" -> "отчёт на проверке или заявка закрыта"
            "no_access" -> "нет доступа"
            "other_department" -> "исполнитель не работает в ЖЭУ заявки"
            "changed" -> "заявка изменилась"
            else -> code
        }

        fun from(json: JSONObject) = StaffTransferResult(
            transferred = json.optJSONArray("transferred")?.let { a -> (0 until a.length()).map { a.getLong(it) } }.orEmpty(),
            skipped = json.optJSONArray("skipped").objects().map { it.getLong("id") to it.optString("reason") },
            awaitingReview = json.optInt("awaitingReview"),
        )
    }
}
