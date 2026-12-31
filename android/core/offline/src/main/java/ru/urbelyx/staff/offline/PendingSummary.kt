package ru.urbelyx.staff.offline

import org.json.JSONObject
import ru.urbelyx.staff.network.NEW_TASK_PATH
import ru.urbelyx.staff.network.SavedNewTask

/** One line of the «Неотправленное» screen, for any role. */
data class PendingItem(
    val operationId: String,
    val applicationId: Long,
    val kind: Kind,
    val createdAt: Long,
    /** Plain-language reason when Core refused the action or it needs checking; null while it simply waits for the network. */
    val problem: String?,
    /** Набранные слова, которые сервер не принял: карточки может уже не быть, прочитать их больше негде. */
    val text: String = "",
    /** Отклонённую строку можно убрать: сама она уже не уйдёт. Отчёт с фото так не убирают. */
    val removable: Boolean = false,
    /** Готовая подпись действия, у которого нет заявки: «Отпуск: Иванов И.». */
    val label: String = "",
    /** В действии есть слова человека, а в них могла быть опасность: пока они в телефоне, людей никто не зовёт. */
    val saidWords: Boolean = false,
    /** Давно набранная заявка: уйдёт, только когда человек подтвердит. */
    val held: Boolean = false,
) {
    /** Решение по заявке, после которого её версия изменится: следующее решение поверх неотправленного ядро не примет. */
    val decides: Boolean get() = kind in setOf(Kind.ASSIGNMENT, Kind.REVIEW_ACCEPT, Kind.REVIEW_RETURN, Kind.TASK_WAIT, Kind.TASK_RESUME, Kind.HANDOVER_REQUEST)

    enum class Kind { STAFF_COMMAND, AI_ANSWER, WORKER_START, WORKER_PROGRESS, WORKER_PHOTO, WORKER_COMPLETION, WORKER_OTHER, ASSIGNMENT, REVIEW_ACCEPT, REVIEW_RETURN, TASK_WAIT, TASK_RESUME, HANDOVER_REQUEST, NEW_TASK }
}

data class PendingSummary(val items: List<PendingItem>) {
    val waiting: Int get() = items.count { it.problem == null }
    val problems: Int get() = items.count { it.problem != null }
    val isEmpty: Boolean get() = items.isEmpty()

    /** Решение по заявке, которое ещё не ушло; null — решать можно. */
    fun decisionFor(applicationId: Long?): PendingItem? = items.lastOrNull { it.applicationId == applicationId && it.decides && it.problem == null }

    companion object {
        val Empty = PendingSummary(emptyList())

        private val workerProblemStates = setOf(
            WorkerOfflineRepository.STATE_CONFLICT, WorkerOfflineRepository.STATE_RECONCILE, WorkerOfflineRepository.STATE_BLOCKED,
            WorkerOfflineRepository.STATE_BLOCKED_AUTH, WorkerOfflineRepository.STATE_BLOCKED_AUTH_UNKNOWN,
        )

        fun of(
            worker: List<WorkerOutboxEntity>, assignments: List<PendingStaffAssignmentEntity>, reviews: List<PendingCompletionReviewEntity>,
            commands: List<PendingStaffCommandEntity> = emptyList(), aiAnswers: List<PendingAiDecisionEntity> = emptyList(),
        ) = PendingSummary(
            (worker.filter { it.state !in setOf(WorkerOfflineRepository.STATE_ACKED, WorkerOfflineRepository.STATE_CANCELLED) }.map { op ->
                PendingItem(op.operationId, op.applicationId, workerKind(op.kind), op.createdAt,
                    if (op.state in workerProblemStates) op.error ?: "Нужно проверить заявку" else null,
                    text = if (op.state in workerProblemStates) typedText(op) else "", removable = isRemovable(op),
                    label = QueuedWait.decode(op.payload).takeIf { op.kind in WAIT_KINDS }?.label.orEmpty(), saidWords = op.kind == WorkerOfflineRepository.KIND_WAIT && typedText(op).isNotBlank())
            } + assignments.map { PendingItem(it.operationId, it.applicationId, PendingItem.Kind.ASSIGNMENT, it.createdAt, it.error, removable = isRemovable(it.error)) } +
                reviews.map {
                    PendingItem(it.operationId, it.applicationId, if (it.decision == "return") PendingItem.Kind.REVIEW_RETURN else PendingItem.Kind.REVIEW_ACCEPT, it.createdAt, it.error,
                        text = if (it.error != null) it.note else "", removable = isRemovable(it.error))
                } + commands.map(::commandItem) +
                aiAnswers.map { PendingItem("ai-${it.suggestionId}", it.applicationId, PendingItem.Kind.AI_ANSWER, it.createdAt, null) })
                .sortedBy { it.createdAt },
        )

        private val WAIT_KINDS = setOf(WorkerOfflineRepository.KIND_WAIT, WorkerOfflineRepository.KIND_RESUME)
        private val TASK_COMMAND = Regex("^/tasks/(\\d+)/(wait|handovers)$")

        private fun commandItem(command: PendingStaffCommandEntity): PendingItem {
            val plain = PendingItem(command.operationId, 0, PendingItem.Kind.STAFF_COMMAND, command.createdAt, command.error, removable = isRemovable(command.error), label = command.label)
            if (command.path == NEW_TASK_PATH) {
                val held = command.error == NEW_TASK_HELD
                return plain.copy(kind = PendingItem.Kind.NEW_TASK, problem = if (held) "Ждала связи больше суток. Проверьте, нужна ли она ещё." else command.error, held = held,
                    text = if (command.error != null) runCatching { SavedNewTask.decode(command.body).words }.getOrDefault("") else "", saidWords = true)
            }
            val (number, action) = TASK_COMMAND.find(command.path)?.destructured ?: return plain
            val words = runCatching { JSONObject(command.body).let { if (action == "wait") it.optString("note") else it.optString("reason") } }.getOrDefault("")
            return plain.copy(
                applicationId = number.toLong(), text = if (command.error != null) words else "", saidWords = words.isNotBlank(),
                kind = when { action == "handovers" -> PendingItem.Kind.HANDOVER_REQUEST; command.method == "DELETE" -> PendingItem.Kind.TASK_RESUME; else -> PendingItem.Kind.TASK_WAIT },
            )
        }

        private fun typedText(op: WorkerOutboxEntity): String = when (op.kind) {
            WorkerOfflineRepository.KIND_PROGRESS -> op.payload
            WorkerOfflineRepository.KIND_WAIT -> QueuedWait.decode(op.payload)?.note.orEmpty()
            WorkerOfflineRepository.KIND_COMPLETE -> QueuedReport.decode(op.payload)?.text.orEmpty()
            else -> ""
        }

        internal fun isRemovable(op: WorkerOutboxEntity): Boolean = op.kind in setOf(WorkerOfflineRepository.KIND_START, WorkerOfflineRepository.KIND_PROGRESS, WorkerOfflineRepository.KIND_WAIT, WorkerOfflineRepository.KIND_RESUME) &&
            op.state in setOf(WorkerOfflineRepository.STATE_CONFLICT, WorkerOfflineRepository.STATE_RECONCILE, WorkerOfflineRepository.STATE_BLOCKED)

        /**
         * Назначение или решение, в котором сервер отказал: сама строка уже не уйдёт, а кнопок действия у человека без прав нет.
         * [REVIEW_FAILED] — ответа не было, решение ещё можно повторить из карточки: такую строку не убираем.
         */
        fun isRemovable(error: String?): Boolean = error != null && error != REVIEW_FAILED

        /** Экран не дождался ответа на решение по отчёту (WorkApp.executeReview). */
        const val REVIEW_FAILED = "review-failed"

        /** Новая заявка ждала больше суток: сама не уходит, пока человек не подтвердит. */
        const val NEW_TASK_HELD = "new-task-held"

        private fun workerKind(kind: String) = when (kind.uppercase()) {
            "START" -> PendingItem.Kind.WORKER_START
            "PROGRESS" -> PendingItem.Kind.WORKER_PROGRESS
            "PHOTO" -> PendingItem.Kind.WORKER_PHOTO
            "WAIT" -> PendingItem.Kind.TASK_WAIT
            "RESUME" -> PendingItem.Kind.TASK_RESUME
            "COMPLETE", "COMPLETION" -> PendingItem.Kind.WORKER_COMPLETION
            else -> PendingItem.Kind.WORKER_OTHER
        }
    }
}
