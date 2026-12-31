package ru.urbelyx.staff.offline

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
) {
    enum class Kind { STAFF_COMMAND, AI_ANSWER, WORKER_START, WORKER_PROGRESS, WORKER_PHOTO, WORKER_COMPLETION, WORKER_OTHER, ASSIGNMENT, REVIEW_ACCEPT, REVIEW_RETURN }
}

data class PendingSummary(val items: List<PendingItem>) {
    val waiting: Int get() = items.count { it.problem == null }
    val problems: Int get() = items.count { it.problem != null }
    val isEmpty: Boolean get() = items.isEmpty()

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
                    text = if (op.state in workerProblemStates) typedText(op) else "", removable = isRemovable(op))
            } + assignments.map { PendingItem(it.operationId, it.applicationId, PendingItem.Kind.ASSIGNMENT, it.createdAt, it.error, removable = isRemovable(it.error)) } +
                reviews.map {
                    PendingItem(it.operationId, it.applicationId, if (it.decision == "return") PendingItem.Kind.REVIEW_RETURN else PendingItem.Kind.REVIEW_ACCEPT, it.createdAt, it.error,
                        text = if (it.error != null) it.note else "", removable = isRemovable(it.error))
                } + commands.map { PendingItem(it.operationId, 0, PendingItem.Kind.STAFF_COMMAND, it.createdAt, it.error, removable = isRemovable(it.error), label = it.label) } +
                aiAnswers.map { PendingItem("ai-${it.suggestionId}", it.applicationId, PendingItem.Kind.AI_ANSWER, it.createdAt, null) })
                .sortedBy { it.createdAt },
        )

        private fun typedText(op: WorkerOutboxEntity): String = when (op.kind) {
            WorkerOfflineRepository.KIND_PROGRESS -> op.payload
            WorkerOfflineRepository.KIND_COMPLETE -> QueuedReport.decode(op.payload)?.text.orEmpty()
            else -> ""
        }

        internal fun isRemovable(op: WorkerOutboxEntity): Boolean = op.kind in setOf(WorkerOfflineRepository.KIND_START, WorkerOfflineRepository.KIND_PROGRESS) &&
            op.state in setOf(WorkerOfflineRepository.STATE_CONFLICT, WorkerOfflineRepository.STATE_RECONCILE, WorkerOfflineRepository.STATE_BLOCKED)

        /**
         * Назначение или решение, в котором сервер отказал: сама строка уже не уйдёт, а кнопок действия у человека без прав нет.
         * [REVIEW_FAILED] — ответа не было, решение ещё можно повторить из карточки: такую строку не убираем.
         */
        internal fun isRemovable(error: String?): Boolean = error != null && error != REVIEW_FAILED

        /** Экран не дождался ответа на решение по отчёту (WorkApp.executeReview). */
        const val REVIEW_FAILED = "review-failed"

        private fun workerKind(kind: String) = when (kind.uppercase()) {
            "START" -> PendingItem.Kind.WORKER_START
            "PROGRESS" -> PendingItem.Kind.WORKER_PROGRESS
            "PHOTO" -> PendingItem.Kind.WORKER_PHOTO
            "COMPLETE", "COMPLETION" -> PendingItem.Kind.WORKER_COMPLETION
            else -> PendingItem.Kind.WORKER_OTHER
        }
    }
}
