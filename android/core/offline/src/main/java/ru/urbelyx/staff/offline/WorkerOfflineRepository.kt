package ru.urbelyx.staff.offline

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import ru.urbelyx.staff.network.FieldResult
import ru.urbelyx.staff.network.WorkerApplication
import java.net.URI
import java.security.MessageDigest
import java.util.UUID

class WorkerOfflineRepository(
    context: Context,
    val database: OfflineDatabase = OfflineDatabase.get(context),
    val attachmentStore: EncryptedAttachmentStore = EncryptedAttachmentStore(context),
) : StaffPendingStore {
    private val dao = database.dao()
    /** Последние очередь и подразделения сотрудника для мгновенного показа. */
    val staffLists = StaffListCache(dao)

    // ---- staff commands: background sync store (StaffCommandSync.kt) ----
    override suspend fun pendingAssignments(profileKey: String) = dao.pendingStaffAssignments(profileKey)
    override suspend fun pendingReviews(profileKey: String) = dao.pendingCompletionReviews(profileKey)
    override suspend fun clearAssignment(operation: PendingStaffAssignmentEntity) = confirmStaffAssignment(operation)
    override suspend fun failAssignment(operation: PendingStaffAssignmentEntity, reason: String) =
        dao.updatePendingStaffAssignmentError(operation.profileKey, operation.applicationId, operation.operationId, reason.take(500))
    override suspend fun clearReview(operation: PendingCompletionReviewEntity) = confirmCompletionReview(operation)
    override suspend fun pendingAiDecisions(profileKey: String) = dao.pendingAiDecisions(profileKey)
    override suspend fun pendingCommands(profileKey: String) = dao.pendingStaffCommands(profileKey)
    override suspend fun clearCommand(command: PendingStaffCommandEntity) { dao.clearPendingStaffCommand(command.operationId) }
    override suspend fun failCommand(command: PendingStaffCommandEntity, reason: String) { dao.updatePendingStaffCommandError(command.operationId, reason.take(500)) }
    override suspend fun seenVersion(operationId: String): Int? = dao.metadata(SEEN_VERSION + operationId)?.toIntOrNull()

    /** Сохранить команду раздела до отправки; ключ повтора создаётся здесь и не меняется при повторах. */
    suspend fun queueStaffCommand(profileKey: String, method: String, path: String, body: String, label: String): PendingStaffCommandEntity {
        require(profileKey.isNotBlank() && method in setOf("POST", "PUT", "DELETE") && path.startsWith("/"))
        val command = PendingStaffCommandEntity(UUID.randomUUID().toString(), profileKey, method, path, body, label.take(200), System.currentTimeMillis())
        dao.insertPendingStaffCommand(command)
        return command
    }

    fun observePendingStaffCommands(profileKey: String) = dao.observePendingStaffCommands(profileKey)
    suspend fun dropStaffCommand(command: PendingStaffCommandEntity) { dao.clearPendingStaffCommand(command.operationId) }
    override suspend fun clearAiDecision(decision: PendingAiDecisionEntity) { dao.clearPendingAiDecision(decision.profileKey, decision.suggestionId) }

    /** Сохранить ответ на подсказку ИИ до отправки; повторный ответ на ту же подсказку не меняет первый. */
    suspend fun queueAiDecision(profileKey: String, suggestionId: Long, applicationId: Long, accept: Boolean): PendingAiDecisionEntity {
        require(profileKey.isNotBlank() && suggestionId > 0 && applicationId > 0)
        dao.insertPendingAiDecision(PendingAiDecisionEntity(profileKey, suggestionId, applicationId, accept, System.currentTimeMillis()))
        return dao.pendingAiDecisions(profileKey).first { it.suggestionId == suggestionId }
    }

    fun observePendingAiDecisions(profileKey: String) = dao.observePendingAiDecisions(profileKey)
    override suspend fun failReview(operation: PendingCompletionReviewEntity, reason: String) = failCompletionReview(operation, reason)

    /** Everything not yet confirmed by Core for this profile, for the network chip and the «Неотправленное» screen. */
    fun observePendingSummary(profileKey: String): Flow<PendingSummary> = combine(
        dao.observeUnsentWorkerOperations(profileKey),
        dao.observePendingStaffAssignments(profileKey),
        dao.observePendingCompletionReviews(profileKey),
    ) { worker, assignments, reviews -> PendingSummary.of(worker, assignments, reviews) }

    fun profileKey(baseUrl: String, login: String): String {
        val normalizedUrl = URI(baseUrl.trim().trimEnd('/')).normalize().toString().trimEnd('/').lowercase()
        val normalizedLogin = login.trim().lowercase()
        require(normalizedUrl.startsWith("https://") && normalizedLogin.isNotBlank())
        return sha256("$normalizedUrl\u0000$normalizedLogin".toByteArray())
    }

    /** Stable local fence for a panel user; it contains no token or password. */
    fun staffProfileKey(baseUrl: String, userId: Long): String {
        val normalizedUrl = URI(baseUrl.trim().trimEnd('/')).normalize().toString().trimEnd('/').lowercase()
        require(normalizedUrl.startsWith("https://") && userId > 0)
        return sha256("$normalizedUrl\u0000staff:$userId".toByteArray())
    }

    suspend fun pendingStaffAssignment(profileKey: String, applicationId: Long): PendingStaffAssignmentEntity? =
        dao.pendingStaffAssignment(profileKey, applicationId)

    suspend fun beginStaffAssignment(profileKey: String, applicationId: Long, assigneeUserId: Long, seenVersion: Int? = null): PendingStaffAssignmentEntity {
        require(profileKey.isNotBlank() && applicationId > 0 && assigneeUserId > 0)
        val operation = PendingStaffAssignmentEntity(
            profileKey = profileKey,
            applicationId = applicationId,
            assigneeUserId = assigneeUserId,
            operationId = UUID.randomUUID().toString(),
            createdAt = System.currentTimeMillis(),
        )
        val stored = dao.beginPendingStaffAssignment(operation)
        require(stored.assigneeUserId == assigneeUserId) { "Предыдущее назначение ещё требует сверки" }
        // Версию запоминаем только для нового назначения: у уже сохранённого остаётся версия первого нажатия.
        if (stored.operationId == operation.operationId && seenVersion != null) {
            dao.saveMetadata(OfflineMetadataEntity(SEEN_VERSION + stored.operationId, seenVersion.toString()))
        }
        return stored
    }

    /**
     * Retry of an assignment the screen still remembers ([knownOperationId]). The background sync may have
     * delivered and cleared it in the meantime; a fresh key would then make Core record a second assignment.
     * So the remembered key is reused: Core answers a repeated key with the stored result.
     */
    suspend fun resumeStaffAssignment(
        profileKey: String, applicationId: Long, assigneeUserId: Long, knownOperationId: String?, seenVersion: Int? = null,
    ): PendingStaffAssignmentEntity {
        if (knownOperationId.isNullOrBlank()) return beginStaffAssignment(profileKey, applicationId, assigneeUserId, seenVersion)
        val stored = dao.pendingStaffAssignment(profileKey, applicationId)
        if (stored != null) {
            require(stored.assigneeUserId == assigneeUserId) { "Предыдущее назначение ещё требует сверки" }
            return stored
        }
        return PendingStaffAssignmentEntity(profileKey = profileKey, applicationId = applicationId, assigneeUserId = assigneeUserId,
            operationId = knownOperationId, createdAt = System.currentTimeMillis())
    }

    /** Версия, с которой уйдёт сохранённое назначение (для отправки с экрана тем же ключом). */
    suspend fun staffAssignmentSeenVersion(operationId: String): Int? = seenVersion(operationId)

    suspend fun confirmStaffAssignment(operation: PendingStaffAssignmentEntity) {
        dao.deleteMetadata(SEEN_VERSION + operation.operationId)
        dao.clearPendingStaffAssignment(operation.profileKey, operation.applicationId, operation.operationId)
    }

    suspend fun pendingCompletionReview(profileKey: String, applicationId: Long): PendingCompletionReviewEntity? =
        dao.pendingCompletionReview(profileKey, applicationId)

    suspend fun pendingCompletionReviews(profileKey: String): List<PendingCompletionReviewEntity> = dao.pendingCompletionReviews(profileKey)

    suspend fun beginCompletionReview(profileKey: String, applicationId: Long, reportId: Long, decision: String, note: String): PendingCompletionReviewEntity {
        require(profileKey.isNotBlank() && applicationId > 0 && reportId > 0 && decision in setOf("accept", "return"))
        val normalized = note.trim().take(MAX_RETURN_REASON)
        require(decision != "return" || normalized.length >= 3)
        return dao.beginPendingCompletionReview(PendingCompletionReviewEntity(
            profileKey = profileKey, applicationId = applicationId, reportId = reportId,
            decision = decision, note = normalized, operationId = UUID.randomUUID().toString(),
            createdAt = System.currentTimeMillis(), error = null,
        ))
    }

    suspend fun confirmCompletionReview(operation: PendingCompletionReviewEntity) {
        dao.clearPendingCompletionReview(operation.profileKey, operation.applicationId, operation.operationId)
    }

    /** A retried decision waits for the network again instead of staying marked as failed. */
    suspend fun resetCompletionReviewError(operation: PendingCompletionReviewEntity) {
        dao.updatePendingCompletionReviewError(operation.profileKey, operation.applicationId, operation.operationId, null)
    }

    suspend fun failCompletionReview(operation: PendingCompletionReviewEntity, error: String) {
        dao.updatePendingCompletionReviewError(operation.profileKey, operation.applicationId, operation.operationId, error.take(500))
    }

    suspend fun saveProfile(baseUrl: String, login: String, displayName: String): String {
        val key = profileKey(baseUrl, login)
        dao.saveProfile(WorkerProfileEntity(key, baseUrl.trim().trimEnd('/'), login, displayName, System.currentTimeMillis()))
        return key
    }

    suspend fun profile(key: String): WorkerProfileEntity? = dao.profile(key)
    suspend fun latestProfileForServer(baseUrl: String): WorkerProfileEntity? = dao.latestProfileForServer(baseUrl.trim().trimEnd('/'))

    suspend fun saveApplications(profileKey: String, applications: List<WorkerApplication>) {
        dao.reconcileApplications(profileKey, applications.map { it.toCache(profileKey) })
    }

    suspend fun saveApplication(profileKey: String, application: WorkerApplication) {
        dao.saveApplication(application.toCache(profileKey))
    }

    suspend fun cachedApplication(profileKey: String, applicationId: Long): WorkerApplication? =
        dao.application(profileKey, applicationId)?.toApplication()

    suspend fun cachedApplicationEntry(profileKey: String, applicationId: Long): WorkerApplicationCacheEntity? =
        dao.application(profileKey, applicationId)

    suspend fun cachedApplications(profileKey: String): List<WorkerApplicationCacheEntity> = dao.cachedApplications(profileKey)

    fun observeApplications(profileKey: String): Flow<List<WorkerApplicationCacheEntity>> = dao.applications(profileKey)
    fun observeApplication(profileKey: String, applicationId: Long): Flow<WorkerApplicationCacheEntity?> = dao.observeApplication(profileKey, applicationId)
    fun observeAttachments(profileKey: String, applicationId: Long): Flow<List<WorkerAttachmentEntity>> = dao.attachments(profileKey, applicationId)
    fun observeOutbox(profileKey: String): Flow<List<WorkerOutboxEntity>> = dao.outbox(profileKey)

    suspend fun draft(profileKey: String, applicationId: Long): WorkerDraftEntity? = dao.draft(profileKey, applicationId)
    suspend fun attachment(attachmentId: String): WorkerAttachmentEntity? = dao.attachment(attachmentId)

    suspend fun saveDraftText(profileKey: String, applicationId: Long, progress: String, completion: String) {
        val old = dao.draft(profileKey, applicationId)
        dao.saveDraft(
            WorkerDraftEntity(
                profileKey = profileKey,
                applicationId = applicationId,
                progressText = progress.take(2000),
                completionText = completion.take(2000),
                revision = (old?.revision ?: 0) + 1,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun addDraftAttachment(profileKey: String, applicationId: Long, mimeType: String, bytes: ByteArray): WorkerAttachmentEntity {
        require(mimeType in SUPPORTED_IMAGE_TYPES) { "Формат фотографии не поддерживается" }
        require(bytes.size in 1..MAX_PHOTO_BYTES) { "Размер фотографии должен быть не более 8 МБ" }
        require(dao.draftAttachments(profileKey, applicationId).size < MAX_PHOTOS_PER_APPLICATION) { "К заявке можно приложить не более 8 фотографий" }
        val id = UUID.randomUUID().toString()
        val row = WorkerAttachmentEntity(
            attachmentId = id,
            profileKey = profileKey,
            applicationId = applicationId,
            encryptedPath = attachmentStore.pathFor(profileKey, id),
            mimeType = mimeType,
            sha256 = "",
            byteCount = 0,
            state = "PREPARING",
            remoteId = null,
            operationId = null,
            error = null,
            createdAt = System.currentTimeMillis(),
        )
        dao.insertAttachment(row)
        return try {
            val stored = attachmentStore.write(profileKey, id, bytes)
            dao.finishAttachmentImport(id, stored.path, stored.sha256, stored.byteCount, "DRAFT", null)
            row.copy(encryptedPath = stored.path, sha256 = stored.sha256, byteCount = stored.byteCount, state = "DRAFT")
        } catch (failure: Exception) {
            dao.finishAttachmentImport(id, row.encryptedPath, "", 0, "IMPORT_FAILED", "Импорт фото прерван; файл сохранён для восстановления или повторного выбора")
            throw failure
        }
    }

    suspend fun recoverPreparedAttachments() {
        for (row in dao.preparingAttachments()) {
            val stored = attachmentStore.recover(row.profileKey, row.attachmentId, row.encryptedPath)
            if (stored == null) {
                dao.finishAttachmentImport(
                    row.attachmentId, row.encryptedPath, "", 0, "IMPORT_FAILED",
                    "Не удалось восстановить файл после прерывания. Выберите фото ещё раз; черновик сохранён.",
                )
            } else {
                dao.finishAttachmentImport(row.attachmentId, stored.path, stored.sha256, stored.byteCount, "DRAFT", null)
            }
        }
    }

    suspend fun markApplicationRevoked(profileKey: String, applicationId: Long) =
        dao.markApplicationRevokedAndReconcile(profileKey, applicationId)

    suspend fun enqueueProgress(profileKey: String, application: WorkerApplication, report: String): WorkerOutboxEntity {
        val normalized = report.trim().take(2000)
        require(normalized.length >= 3) { "Сообщение должно содержать не менее 3 символов" }
        val now = System.currentTimeMillis()
        val prerequisite = ensureStart(profileKey, application, now)
        val op = WorkerOutboxEntity(
            operationId = UUID.randomUUID().toString(), profileKey = profileKey, applicationId = application.id,
            kind = KIND_PROGRESS, payload = normalized, expectedStatus = effectiveStatus(application, prerequisite),
            attachmentId = null, state = STATE_PENDING, createdAt = now, attempts = 0, error = null,
        )
        val draft = dao.draft(profileKey, application.id)
        val nextDraft = WorkerDraftEntity(profileKey, application.id, normalized, draft?.completionText.orEmpty(), (draft?.revision ?: 0) + 1, now)
        val prior = dao.unresolvedOperationIds(profileKey, application.id)
        val deps = (prior + listOfNotNull(prerequisite?.operationId)).distinct().map { WorkerOutboxDependencyEntity(op.operationId, it) }
        database.withTransaction {
            dao.saveDraft(nextDraft)
            prerequisite?.let { dao.insertOperation(it) }
            dao.insertOperation(op)
            if (deps.isNotEmpty()) dao.insertDependencies(deps)
        }
        return op
    }

    suspend fun enqueueStart(profileKey: String, application: WorkerApplication): WorkerOutboxEntity {
        require(application.status in setOf("new", "needs_clarification"))
        dao.unresolvedOperation(profileKey, application.id, KIND_START)?.let { return it }
        val existing = dao.unresolvedOperationIds(profileKey, application.id)
        val now = System.currentTimeMillis()
        val op = WorkerOutboxEntity(UUID.randomUUID().toString(), profileKey, application.id, KIND_START, "", application.status, null, STATE_PENDING, now, 0, null)
        val deps = existing.map { WorkerOutboxDependencyEntity(op.operationId, it) }
        database.withTransaction {
            dao.insertOperation(op)
            if (deps.isNotEmpty()) dao.insertDependencies(deps)
        }
        return op
    }

    suspend fun enqueueCompletion(profileKey: String, application: WorkerApplication, result: String, fieldResult: FieldResult? = null): WorkerOutboxEntity {
        val normalized = result.trim().take(2000)
        require(normalized.length >= 5) { "Результат должен содержать не менее 5 символов" }
        application.fieldWork?.takeIf { !it.cancelled }?.let { work ->
            val missing = if (fieldResult == null) "Выберите результат и укажите показания счётчика" else fieldResult.missing(work)
            require(missing == null) { missing.orEmpty() }
        }
        val payload = CompletionPayload.encode(normalized, fieldResult)
        dao.unresolvedOperation(profileKey, application.id, KIND_COMPLETE)?.let { existing ->
            require(existing.payload == payload) { "Уже есть отчёт в очереди; сначала дождитесь сверки его результата" }
            return existing
        }
        val now = System.currentTimeMillis()
        val prerequisite = ensureStart(profileKey, application, now)
        val existingIds = (dao.unresolvedOperationIds(profileKey, application.id) + listOfNotNull(prerequisite?.operationId)).distinct()
        val draft = dao.draft(profileKey, application.id)
        val nextDraft = WorkerDraftEntity(profileKey, application.id, draft?.progressText.orEmpty(), normalized, (draft?.revision ?: 0) + 1, now)
        val attachments = dao.draftAttachments(profileKey, application.id)
        require(attachments.none { it.state in setOf("PREPARING", "IMPORT_FAILED") }) {
            "Сначала восстановите или повторно выберите фото с ошибкой импорта"
        }
        val photoOperations = attachments.mapNotNull { attachment ->
            if (attachment.state == "REMOTE_READY") return@mapNotNull null
            val existing = attachment.operationId?.let { dao.operation(it) }
            if (existing != null) {
                require(existing.state !in setOf(STATE_BLOCKED, STATE_RECONCILE, STATE_CONFLICT, STATE_BLOCKED_AUTH)) {
                    "Фото требует сверки; сохранённые байты и отчёт оставлены на устройстве"
                }
                Triple(attachment.copy(state = "QUEUED", error = null), existing, false)
            } else {
                val operationId = UUID.randomUUID().toString()
                Triple(attachment.copy(state = "QUEUED", operationId = operationId, error = null), WorkerOutboxEntity(
                    operationId = operationId, profileKey = profileKey, applicationId = application.id,
                    kind = KIND_PHOTO, payload = "", expectedStatus = effectiveStatus(application, prerequisite),
                    attachmentId = attachment.attachmentId, state = STATE_PENDING, createdAt = now + 1,
                    attempts = 0, error = null,
                ), true)
            }
        }
        val completion = WorkerOutboxEntity(
            operationId = UUID.randomUUID().toString(), profileKey = profileKey, applicationId = application.id,
            kind = KIND_COMPLETE, payload = payload, expectedStatus = effectiveStatus(application, prerequisite),
            attachmentId = null, state = STATE_PENDING, createdAt = now + 2, attempts = 0, error = null,
        )
        val finalDependencies = mutableListOf<WorkerOutboxDependencyEntity>()
        existingIds.forEach { finalDependencies += WorkerOutboxDependencyEntity(completion.operationId, it) }
        photoOperations.forEach { (_, photoOp, isNew) ->
            if (isNew) existingIds.forEach { finalDependencies += WorkerOutboxDependencyEntity(photoOp.operationId, it) }
            finalDependencies += WorkerOutboxDependencyEntity(completion.operationId, photoOp.operationId)
        }
        database.withTransaction {
            dao.saveDraft(nextDraft)
            prerequisite?.let { dao.insertOperation(it) }
            photoOperations.forEach { (attachment, photoOp, isNew) ->
                dao.queueAttachment(attachment.attachmentId, attachment.state, photoOp.operationId, null)
                if (isNew) dao.insertOperation(photoOp)
            }
            dao.insertOperation(completion)
            if (finalDependencies.isNotEmpty()) dao.insertDependencies(finalDependencies.distinct())
        }
        return completion
    }

    suspend fun recoverInFlight(profileKey: String) = dao.recoverInFlight(profileKey)
    suspend fun nextReadyOperation(profileKey: String): WorkerOutboxEntity? = dao.nextReadyOperation(profileKey)
    suspend fun claim(operationId: String): Boolean = dao.claimOperation(operationId) == 1
    suspend fun operation(operationId: String): WorkerOutboxEntity? = dao.operation(operationId)
    suspend fun acknowledge(operation: WorkerOutboxEntity, application: WorkerApplication, photoId: Long? = null) =
        dao.acknowledge(operation, application.toCache(operation.profileKey), photoId)

    suspend fun updateState(operation: WorkerOutboxEntity, state: String, error: String?) =
        dao.updateOperation(operation.operationId, state, operation.attempts, error)

    suspend fun updatePhotoState(operation: WorkerOutboxEntity, state: String, error: String?) {
        operation.attachmentId?.let { dao.updateAttachment(it, state, null, error) }
    }

    suspend fun blockProfile(profileKey: String, reason: String) = dao.blockProfile(profileKey, reason)
    suspend fun releaseProfileAfterLogin(profileKey: String) = dao.releaseProfileAfterLogin(profileKey)
    suspend fun pendingCount(profileKey: String): Int = dao.pendingCount(profileKey)
    suspend fun syncableCount(profileKey: String): Int = dao.syncableCount(profileKey)

    private suspend fun ensureStart(profileKey: String, application: WorkerApplication, now: Long): WorkerOutboxEntity? {
        if (application.status == "in_progress") return null
        require(application.status in setOf("new", "needs_clarification")) { "Текущий статус не позволяет начать работу" }
        val pending = dao.unresolvedOperationIds(profileKey, application.id)
        if (pending.isNotEmpty()) return null // keep existing command order; caller will depend on it
        return WorkerOutboxEntity(
            operationId = UUID.randomUUID().toString(), profileKey = profileKey, applicationId = application.id,
            kind = KIND_START, payload = "", expectedStatus = application.status, attachmentId = null,
            state = STATE_PENDING, createdAt = now, attempts = 0, error = null,
        )
    }

    private fun effectiveStatus(application: WorkerApplication, prerequisite: WorkerOutboxEntity?): String =
        if (prerequisite != null || application.status in setOf("new", "needs_clarification")) "in_progress" else application.status

    companion object {
        /** Ключ в offline_metadata: версия заявки, которую видел человек при назначении (по ключу операции). */
        private const val SEEN_VERSION = "seen_version:"
        const val KIND_START = "START"
        const val KIND_PROGRESS = "PROGRESS"
        const val KIND_PHOTO = "PHOTO"
        const val KIND_COMPLETE = "COMPLETE"
        const val STATE_PENDING = "PENDING"
        const val STATE_SENDING = "SENDING"
        const val STATE_UNKNOWN = "UNKNOWN"
        const val STATE_ACKED = "ACKED"
        const val STATE_CONFLICT = "CONFLICT"
        const val STATE_RECONCILE = "RECONCILE_REQUIRED"
        const val STATE_BLOCKED = "BLOCKED"
        const val STATE_BLOCKED_AUTH = "BLOCKED_AUTH"
        const val STATE_BLOCKED_AUTH_UNKNOWN = "BLOCKED_AUTH_UNKNOWN"
        const val CACHE_ACTIVE_TTL_MILLIS = 24 * 60 * 60 * 1000L
        /** Предел причины возврата в договоре ядра (`TaskReturn.reason`): длиннее ядро не примет. */
        const val MAX_RETURN_REASON = 500
        const val MAX_PHOTO_BYTES = 8 * 1024 * 1024
        const val MAX_PHOTOS_PER_APPLICATION = 8
        val SUPPORTED_IMAGE_TYPES = setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "image/avif")

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
