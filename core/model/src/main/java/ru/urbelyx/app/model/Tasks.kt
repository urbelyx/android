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
    val createdAt: String,
    val closedAt: String?,
)

data class TaskPage(val items: List<Task>, val nextCursor: String?)

data class Person(val id: String, val name: String, val phone: String?, val roles: List<String>, val serviceIds: List<String>, val active: Boolean)

data class Service(val id: String, val title: String)

data class WorkType(val id: String, val title: String, val serviceId: String?, val notification: Boolean)

data class Session(val token: String, val expiresAt: String, val mustChangePassword: Boolean)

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
