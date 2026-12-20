package ru.urbelyx.staff.offline

/** One line of the «Неотправленное» screen, for any role. */
data class PendingItem(
    val operationId: String,
    val applicationId: Long,
    val kind: Kind,
    val createdAt: Long,
    /** Plain-language reason when Core refused the action or it needs checking; null while it simply waits for the network. */
    val problem: String?,
) {
    enum class Kind { WORKER_START, WORKER_PROGRESS, WORKER_PHOTO, WORKER_COMPLETION, WORKER_OTHER, ASSIGNMENT, REVIEW_ACCEPT, REVIEW_RETURN }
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

        fun of(worker: List<WorkerOutboxEntity>, assignments: List<PendingStaffAssignmentEntity>, reviews: List<PendingCompletionReviewEntity>) = PendingSummary(
            (worker.filter { it.state != WorkerOfflineRepository.STATE_ACKED }.map { op ->
                PendingItem(op.operationId, op.applicationId, workerKind(op.kind), op.createdAt,
                    if (op.state in workerProblemStates) op.error ?: "Нужно проверить заявку" else null)
            } + assignments.map { PendingItem(it.operationId, it.applicationId, PendingItem.Kind.ASSIGNMENT, it.createdAt, it.error) } +
                reviews.map { PendingItem(it.operationId, it.applicationId, if (it.decision == "return") PendingItem.Kind.REVIEW_RETURN else PendingItem.Kind.REVIEW_ACCEPT, it.createdAt, it.error) })
                .sortedBy { it.createdAt },
        )

        private fun workerKind(kind: String) = when (kind.uppercase()) {
            "START" -> PendingItem.Kind.WORKER_START
            "PROGRESS" -> PendingItem.Kind.WORKER_PROGRESS
            "PHOTO" -> PendingItem.Kind.WORKER_PHOTO
            "COMPLETE", "COMPLETION" -> PendingItem.Kind.WORKER_COMPLETION
            else -> PendingItem.Kind.WORKER_OTHER
        }
    }
}
