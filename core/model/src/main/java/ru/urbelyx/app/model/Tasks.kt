package ru.urbelyx.app.model

/** Статус задачи из договора. */
enum class TaskStatus(val code: String, val title: String) {
    NEW("new", "В очереди"),
    ASSIGNED("assigned", "Назначена"),
    IN_PROGRESS("in_progress", "В работе"),
    DONE("done", "Выполнена"),
    CLOSED("closed", "Закрыта"),
    CANCELLED("cancelled", "Отменена");

    val open: Boolean get() = this == NEW || this == ASSIGNED || this == IN_PROGRESS

    companion object {
        fun from(code: String): TaskStatus = entries.firstOrNull { it.code == code } ?: NEW
    }
}

data class TaskAddress(val houseId: String?, val text: String, val premise: String?, val entrance: String?) {
    /** Адрес одной строкой: «ул. Ленина, 1, кв. 5, под. 2». */
    fun line(): String = buildList {
        add(text)
        premise?.takeIf { it.isNotBlank() }?.let { add("кв. $it") }
        entrance?.takeIf { it.isNotBlank() }?.let { add("под. $it") }
    }.joinToString(", ")
}

/** Задача так, как её отдаёт ядро (`Task` в договоре). Время — строки ISO 8601. */
data class Task(
    val id: String,
    /** Короткий номер для людей («№1495»). */
    val number: Int,
    /** Растёт при каждом изменении; передаётся в действие, чтобы не затереть чужое (409 stale_version). */
    val version: Int,
    val workTypeTitle: String?,
    val serviceName: String?,
    val assigneeName: String?,
    val workTypeId: String?,
    val title: String,
    val description: String?,
    val address: TaskAddress,
    val applicantPhone: String?,
    val serviceId: String,
    val status: TaskStatus,
    val sourceKind: String,
    val assigneeId: String?,
    val needsAttention: Boolean,
    val attentionReason: String?,
    val escalationLevel: Int,
    val startedAt: String?,
    val dueAt: String,
    val receivedAt: String,
    val emergencyGroup: String?,
    val externalState: String?,
    val resultNote: String?,
    val resolution: String?,
    val cancelReason: String?,
    val returnReason: String?,
    val transferReason: String?,
    val createdAt: String,
    /** Сколько фото приложено. */
    val photoCount: Int = 0,
    val closedAt: String?,
)

data class TaskPage(val items: List<Task>, val nextCursor: String?, val total: Int?)

data class Person(val id: String, val name: String, val phone: String?, val roles: List<String>, val serviceIds: List<String>, val active: Boolean)

data class Service(val id: String, val title: String)

data class WorkType(val id: String, val title: String, val serviceId: String?, val notification: Boolean)

data class Session(
    val token: String, val expiresAt: String, val mustChangePassword: Boolean,
    /** Для роли обязателен второй шаг входа, а он ещё не подключён (договор 0.14.0). */
    val mustSetUpSecondFactor: Boolean = false,
    /** Подтверждён ли телефон: not_required, pending, approved или none (договор 0.16.0). */
    val deviceApproval: String = "not_required",
)

/** Мой телефон: [state] not_required / pending / approved / none; [secret] приходит один раз после подтверждения. */
data class TrustedDevice(val state: String, val waitingFor: String?, val message: String?, val secret: String?)

/** Вход в панель ждёт ответа «Это вы?»: откуда и три числа — одно из них показано в панели. */
data class LoginRequest(val id: String, val where: String, val choices: List<String>, val createdAt: String, val expiresAt: String)

/** Телефон сотрудника, ждущий подтверждения начальника. */
data class DeviceInfo(val id: String, val personId: String, val personName: String, val name: String, val state: String, val createdAt: String)

/** Код входа работника от мастера: [qr] — текст для QR-кода, действует до [expiresAt] и один раз. */
data class LoginCode(val code: String, val expiresAt: String, val qr: String)

/** Второй шаг входа: подключён ли и обязателен ли для роли. */
data class SecondFactorState(val enabled: Boolean, val required: Boolean)

/** Секрет для приложения-аутентификатора: [secret] для ручного ввода, [uri] — otpauth:// для открытия. Показывается один раз. */
data class SecondFactorSetup(val secret: String, val uri: String)

/** Дом из справочника (копия учётной системы). [serviceId] — участок, которому идут задачи по дому. */
data class House(val id: String, val addressText: String, val serviceId: String?)

/** Новая задача вручную (`TaskCreate`). Службу и срок выбирает ядро. */
data class NewTask(
    val workTypeId: String,
    val title: String,
    val description: String?,
    val houseId: String?,
    val addressText: String,
    val premise: String?,
    val entrance: String?,
    val applicantPhone: String?,
)

/** Смена дежурства в службе. */
data class DutyShift(val id: String, val serviceId: String, val personId: String, val startsAt: String, val endsAt: String)

/** Черновик оповещения жителям по дому (плановые работы, отключения). Жителям пока не публикуется. */
data class HouseNotice(val id: String, val addressText: String, val title: String, val text: String?, val receivedAt: String, val untilAt: String?)

/** Счётчики вкладок списка (`GET /tasks/counts`). */
data class TaskCounts(
    val open: Int, val needsAttention: Int, val unassigned: Int, val overdue: Int,
    val inProgress: Int, val awaitingConfirm: Int, val emergency: Int, val mine: Int,
)

/** Строка истории задачи: кто, что и когда сделал. [actorName] пусто — сделала программа. */
data class TaskEvent(
    val at: String, val action: String, val actorName: String?, val toStatus: TaskStatus?,
    val assigneeName: String?, val serviceName: String?, val level: Int?,
)

/** Нагрузка сотрудника службы — для выбора, кому назначить. */
data class Workload(val personId: String, val name: String, val onDuty: Boolean, val open: Int, val inProgress: Int)

/** Фото к задаче (сам снимок — отдельным запросом). */
data class TaskPhoto(val id: String, val authorId: String, val authorName: String?, val contentType: String, val createdAt: String)

/** Версии приложения: последняя и минимальная сборка (versionCode). 0 — не объявлено. */
data class AppVersion(
    val latestBuild: Int, val latestVersion: String?, val minBuild: Int,
    val downloadUrl: String?, val sha256: String?, val notes: String?,
)
