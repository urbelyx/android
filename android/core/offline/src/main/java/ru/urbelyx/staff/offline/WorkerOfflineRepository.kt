package ru.urbelyx.staff.offline

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import org.json.JSONObject
import ru.urbelyx.staff.network.FieldResult
import ru.urbelyx.staff.network.NEW_TASK_PATH
import ru.urbelyx.staff.network.NewTaskReport
import ru.urbelyx.staff.network.SavedNewTask
import ru.urbelyx.staff.network.TaskWait
import ru.urbelyx.staff.network.WaitReason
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
    override suspend fun clearCommand(command: PendingStaffCommandEntity) = dropStaffCommand(command)
    override suspend fun failCommand(command: PendingStaffCommandEntity, reason: String) { dao.updatePendingStaffCommandError(command.operationId, reason.take(500)) }
    override suspend fun seenVersion(operationId: String): Int? = dao.metadata(SEEN_VERSION + operationId)?.toIntOrNull()

    /** Сохранить команду раздела до отправки; ключ повтора создаётся здесь и не меняется при повторах. */
    suspend fun queueStaffCommand(profileKey: String, method: String, path: String, body: String, label: String, operationId: String = UUID.randomUUID().toString()): PendingStaffCommandEntity {
        require(profileKey.isNotBlank() && method in setOf("POST", "PUT", "DELETE") && path.startsWith("/"))
        val command = PendingStaffCommandEntity(operationId, profileKey, method, path, body, label.take(200), System.currentTimeMillis())
        dao.insertPendingStaffCommand(command)
        return command
    }

    fun observePendingStaffCommands(profileKey: String) = dao.observePendingStaffCommands(profileKey)
    suspend fun dropStaffCommand(command: PendingStaffCommandEntity) {
        dao.deleteMetadata(CONFIRMED + command.operationId)
        dao.clearPendingStaffCommand(command.operationId)
    }

    override suspend fun confirmed(operationId: String): Boolean = dao.metadata(CONFIRMED + operationId) != null
    override suspend fun saveCommandBody(command: PendingStaffCommandEntity, body: String) = dao.updatePendingStaffCommandBody(command.operationId, body)

    /** Человек посмотрел на давно набранную заявку и подтвердил, что она ещё нужна. */
    suspend fun confirmNewTask(operationId: String) = database.withTransaction {
        dao.saveMetadata(OfflineMetadataEntity(CONFIRMED + operationId, "1"))
        dao.updatePendingStaffCommandError(operationId, null)
    }

    /** Забрать отклонённую заявку обратно в форму: из очереди она уходит. null — её там уже нет или она ещё может уйти сама. */
    suspend fun takeBackNewTask(profileKey: String, operationId: String): SavedNewTask? = database.withTransaction {
        val command = dao.pendingStaffCommands(profileKey).firstOrNull { it.operationId == operationId && it.path == NEW_TASK_PATH && it.error != null && it.error != PendingSummary.NEW_TASK_HELD }
        command?.let { dropStaffCommand(it); runCatching { SavedNewTask.decode(it.body) }.getOrNull() }
    }
    override suspend fun clearAiDecision(decision: PendingAiDecisionEntity) { dao.clearPendingAiDecision(decision.profileKey, decision.suggestionId) }

    /** Сохранить ответ на подсказку ИИ до отправки; повторный ответ на ту же подсказку не меняет первый. */
    suspend fun queueAiDecision(profileKey: String, suggestionId: Long, applicationId: Long, accept: Boolean): PendingAiDecisionEntity {
        require(profileKey.isNotBlank() && suggestionId > 0 && applicationId > 0)
        dao.insertPendingAiDecision(PendingAiDecisionEntity(profileKey, suggestionId, applicationId, accept, System.currentTimeMillis()))
        return dao.pendingAiDecisions(profileKey).first { it.suggestionId == suggestionId }
    }

    fun observePendingAiDecisions(profileKey: String) = dao.observePendingAiDecisions(profileKey)
    override suspend fun failReview(operation: PendingCompletionReviewEntity, reason: String) = failCompletionReview(operation, reason)

    /**
     * Everything not yet confirmed by Core for this profile, for the network chip and the «Неотправленное» screen.
     * [workKey] — очередь своей работы мастера: у него два ключа, а список неотправленного один.
     */
    fun observePendingSummary(profileKey: String, workKey: String? = null): Flow<PendingSummary> = combine(
        dao.observeUnsentWorkerOperations(workKey ?: profileKey),
        dao.observePendingStaffAssignments(profileKey),
        dao.observePendingCompletionReviews(profileKey),
        dao.observePendingStaffCommands(profileKey),
        dao.observePendingAiDecisions(profileKey),
    ) { worker, assignments, reviews, commands, answers -> PendingSummary.of(worker, assignments, reviews, commands, answers) }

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
        // Отказанное назначение уже не уйдёт и новому выбору не мешает.
        dao.pendingStaffAssignment(profileKey, applicationId)?.takeIf { PendingSummary.isRemovable(it.error) }?.let { confirmStaffAssignment(it) }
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

    suspend fun beginCompletionReview(profileKey: String, applicationId: Long, reportId: Long, decision: String, note: String, seenVersion: Int? = null): PendingCompletionReviewEntity {
        require(profileKey.isNotBlank() && applicationId > 0 && reportId > 0 && decision in setOf("accept", "return"))
        val normalized = note.trim().take(MAX_RETURN_REASON)
        require(decision != "return" || normalized.length >= 3)
        val operationId = UUID.randomUUID().toString()
        val stored = dao.beginPendingCompletionReview(PendingCompletionReviewEntity(
            profileKey = profileKey, applicationId = applicationId, reportId = reportId,
            decision = decision, note = normalized, operationId = operationId,
            createdAt = System.currentTimeMillis(), error = null,
        ))
        // У уже сохранённого решения остаётся версия первого нажатия — как у назначения.
        if (stored.operationId == operationId && seenVersion != null) {
            dao.saveMetadata(OfflineMetadataEntity(SEEN_VERSION + operationId, seenVersion.toString()))
        }
        return stored
    }

    suspend fun confirmCompletionReview(operation: PendingCompletionReviewEntity) {
        dao.deleteMetadata(SEEN_VERSION + operation.operationId)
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
        database.withTransaction {
            dao.reconcileApplications(profileKey, applications.map { it.toCache(profileKey) })
            applications.forEach { remember(profileKey, it) }
            forgetResidents(profileKey)
        }
    }

    suspend fun saveApplication(profileKey: String, application: WorkerApplication, assignmentState: String = "ACTIVE") {
        // Сначала телефон, потом строка: экран перечитывает заявку по изменению строки.
        remember(profileKey, application)
        dao.saveApplication(application.toCache(profileKey).copy(assignmentState = assignmentState))
    }

    /**
     * Убрать данные жителя из всех заявок, которых у работника больше нет (передали, закрыли, отменили), и из отчётов,
     * которые уже на сервере. Неотправленный отчёт не трогаем: он обязан уйти тем же содержимым, что и в первый раз.
     * Проходит по всем строкам, а не только по новым: чистит и то, что сохранила прежняя версия приложения.
     */
    private suspend fun forgetResidents(profileKey: String) {
        for (row in dao.cachedApplications(profileKey)) {
            if (row.assignmentState == "ACTIVE") continue
            dao.deleteMetadata(phoneKey(profileKey, row.applicationId))
            dao.deleteMetadata(waitKey(profileKey, row.applicationId))
            val key = seenKey(profileKey, row.applicationId)
            val seen = dao.metadata(key)
            val stripped = ResidentPrivacy.strip(row, seen)
            if (stripped != row) dao.saveApplication(stripped)
            if (seen != null) ResidentPrivacy.stripSeen(seen).let { if (it != seen) dao.saveMetadata(OfflineMetadataEntity(key, it)) }
        }
        for (report in dao.finishedReports(profileKey)) {
            val payload = ResidentPrivacy.stripReport(report.payload)
            if (payload != report.payload) dao.updatePayload(report.operationId, payload)
        }
    }

    /**
     * Содержание заявки, показанное работнику: с ним уйдёт отчёт, чтобы ядро заметило, что изменилось без сети.
     * Ожидание: без связи тоже видно, чего ждём и до какого дня.
     * И телефон жителя: позвонить можно и без интернета. Ядро перестало его отдавать — убираем и с телефона.
     */
    private suspend fun remember(profileKey: String, application: WorkerApplication) {
        val phone = phoneKey(profileKey, application.id)
        if (application.residentPhone.isBlank()) dao.deleteMetadata(phone) else dao.saveMetadata(OfflineMetadataEntity(phone, application.residentPhone))
        val wait = waitKey(profileKey, application.id)
        application.wait?.let { dao.saveMetadata(OfflineMetadataEntity(wait, it.toJson().toString())) } ?: dao.deleteMetadata(wait)
        if (application.seenContent.isNotBlank()) dao.saveMetadata(OfflineMetadataEntity(seenKey(profileKey, application.id), application.seenContent))
    }

    private fun seenKey(profileKey: String, applicationId: Long) = "$SEEN_CONTENT$profileKey:$applicationId"

    private fun waitKey(profileKey: String, applicationId: Long) = "$TASK_WAIT$profileKey:$applicationId"

    private fun phoneKey(profileKey: String, applicationId: Long) = "$RESIDENT_PHONE$profileKey:$applicationId"

    suspend fun cachedApplication(profileKey: String, applicationId: Long): WorkerApplication? =
        dao.application(profileKey, applicationId)?.let { withPhone(it) }

    /** Сохранённая заявка с пометкой «ждёт»: её видно и в списке. */
    suspend fun withWait(entry: WorkerApplicationCacheEntity): WorkerApplication = entry.toApplication().copy(
        wait = if (entry.assignmentState == "ACTIVE") dao.metadata(waitKey(entry.profileKey, entry.applicationId))?.let { runCatching { TaskWait.fromJson(JSONObject(it)) }.getOrNull() } else null,
    )

    /** Сохранённая заявка вместе с телефоном жителя и ожиданием; у заявки, которой у работника больше нет, их нет. */
    suspend fun withPhone(entry: WorkerApplicationCacheEntity): WorkerApplication = withWait(entry).copy(
        residentPhone = if (entry.assignmentState == "ACTIVE") dao.metadata(phoneKey(entry.profileKey, entry.applicationId)).orEmpty() else "",
    )

    suspend fun cachedApplicationEntry(profileKey: String, applicationId: Long): WorkerApplicationCacheEntity? =
        dao.application(profileKey, applicationId)

    suspend fun cachedApplications(profileKey: String): List<WorkerApplicationCacheEntity> = dao.cachedApplications(profileKey)

    fun observeApplications(profileKey: String): Flow<List<WorkerApplicationCacheEntity>> = dao.applications(profileKey)
    fun observeApplication(profileKey: String, applicationId: Long): Flow<WorkerApplicationCacheEntity?> = dao.observeApplication(profileKey, applicationId)
    fun observeAttachments(profileKey: String, applicationId: Long): Flow<List<WorkerAttachmentEntity>> = dao.attachments(profileKey, applicationId)
    fun observeOutbox(profileKey: String): Flow<List<WorkerOutboxEntity>> = dao.outbox(profileKey)

    /**
     * Заявки, по которым на телефоне осталось неотправленное: действие в очереди, снимок или текст, набранный после последней отправки.
     * Текст отправленного отчёта тоже лежит в черновике, поэтому сравниваем время.
     */
    suspend fun unsentWork(profileKey: String): Set<Long> {
        val operations = dao.allOperations().filter { it.profileKey == profileKey && it.state != STATE_CANCELLED }
        fun sentAt(kind: String, applicationId: Long) = operations.filter { it.kind == kind && it.applicationId == applicationId }.maxOfOrNull { it.createdAt } ?: 0
        val drafts = dao.allDrafts().filter { it.profileKey == profileKey && (
            it.completionText.isNotBlank() && it.updatedAt > sentAt(KIND_COMPLETE, it.applicationId) || it.progressText.isNotBlank() && it.updatedAt > sentAt(KIND_PROGRESS, it.applicationId)) }
        return operations.filter { it.state != STATE_ACKED }.mapTo(mutableSetOf()) { it.applicationId } +
            dao.allAttachments().filter { it.profileKey == profileKey && it.state == "DRAFT" }.map { it.applicationId } +
            drafts.map { it.applicationId }
    }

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

    /** Фото, которое выбрал или снял человек: в отчёт оно попадает уже JPEG и нужного размера. Не открылось — [UnreadablePhotoException]. */
    suspend fun importPhoto(profileKey: String, applicationId: Long, source: ByteArray): WorkerAttachmentEntity =
        addDraftAttachment(profileKey, applicationId, PhotoPrep.JPEG, PhotoPrep.toJpeg(source))

    suspend fun addDraftAttachment(profileKey: String, applicationId: Long, mimeType: String, bytes: ByteArray): WorkerAttachmentEntity {
        require(mimeType in SUPPORTED_IMAGE_TYPES) { "Формат фотографии не поддерживается" }
        require(bytes.size in 1..MAX_PHOTO_BYTES) { "Размер фотографии должен быть не более 8 МБ" }
        // Уже отправленные снимки не мешают приложить новые к исправленному отчёту.
        require(dao.draftAttachments(profileKey, applicationId).count { it.state !in setOf("REMOTE_READY", "IMPORT_FAILED") } < MAX_PHOTOS_PER_APPLICATION) { "К заявке можно приложить не более 8 фотографий" }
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

    suspend fun markApplicationRevoked(profileKey: String, applicationId: Long) = database.withTransaction {
        dao.markApplicationRevokedAndReconcile(profileKey, applicationId)
        forgetResidents(profileKey)
    }

    /** Запись о ходе работ. Уходит следом за «начать работу», но от него не зависит: в словах может быть опасность. */
    suspend fun enqueueProgress(profileKey: String, application: WorkerApplication, report: String): WorkerOutboxEntity {
        val normalized = report.trim().take(2000)
        require(normalized.length >= 3) { "Сообщение должно содержать не менее 3 символов" }
        val now = System.currentTimeMillis()
        val prerequisite = ensureStart(profileKey, application, now)
        val op = WorkerOutboxEntity(
            operationId = UUID.randomUUID().toString(), profileKey = profileKey, applicationId = application.id,
            kind = KIND_PROGRESS, payload = normalized, expectedStatus = effectiveStatus(application, prerequisite),
            attachmentId = null, state = STATE_PENDING, createdAt = now + 1, attempts = 0, error = null,
        )
        val draft = dao.draft(profileKey, application.id)
        // Запись уже в очереди: останься она и в поле, её легко отправить второй раз.
        val nextDraft = WorkerDraftEntity(profileKey, application.id, "", draft?.completionText.orEmpty(), (draft?.revision ?: 0) + 1, now)
        database.withTransaction {
            dao.saveDraft(nextDraft)
            prerequisite?.let { dao.insertOperation(it) }
            dao.insertOperation(op)
        }
        return op
    }

    /** UUID заявки, запомненный вместе с карточкой; пусто — карточку сохранила прежняя версия приложения. */
    suspend fun taskId(profileKey: String, applicationId: Long): String =
        dao.metadata(seenKey(profileKey, applicationId))?.let { runCatching { JSONObject(it).optString("taskId") }.getOrNull() }.orEmpty()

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

    /**
     * «Отложить» ([reason] указана) или «Продолжить» без связи. [label] — чем это показать в списке и в карточке.
     * Прежний отказ по той же заявке заменяется; ждущее действие второй раз не добавляется.
     */
    suspend fun enqueueWait(
        profileKey: String, application: WorkerApplication, reason: WaitReason?, until: String, note: String, label: String, operationId: String = UUID.randomUUID().toString(),
    ): WorkerOutboxEntity = database.withTransaction {
        for (kind in listOf(KIND_WAIT, KIND_RESUME)) {
            val old = dao.unresolvedOperation(profileKey, application.id, kind) ?: continue
            if (!PendingSummary.isRemovable(old)) return@withTransaction old
            dao.updateOperation(old.operationId, STATE_CANCELLED, old.attempts, null)
        }
        val payload = QueuedWait(reason?.code.orEmpty(), until, note.trim(), label, application.wait?.let { "${it.reason}:${it.until}" }.orEmpty()).encode()
        WorkerOutboxEntity(operationId, profileKey, application.id, if (reason != null) KIND_WAIT else KIND_RESUME, payload, application.status, null, STATE_PENDING,
            System.currentTimeMillis(), 0, null).also { dao.insertOperation(it) }
    }

    /**
     * Отчёт о выполнении. Уходит первым, его фото — следом: сервер сохранит отчёт, даже если заявку изменили, передали или
     * отменили. «Начать работу» перед отчётом не нужно: ядро принимает отчёт и по назначенной заявке. [performedAt] — «Когда выполнено», указывает работник. [keepPhotoIds] — фото прежней, отклонённой версии,
     * они уже на сервере.
     */
    suspend fun enqueueCompletion(
        profileKey: String, application: WorkerApplication, result: String, fieldResult: FieldResult? = null,
        performedAt: Long = System.currentTimeMillis(), keepPhotoIds: List<String> = emptyList(),
    ): WorkerOutboxEntity {
        val normalized = result.trim().take(2000)
        require(normalized.length >= 5) { "Результат должен содержать не менее 5 символов" }
        application.fieldWork?.takeIf { !it.cancelled }?.let { work ->
            val missing = if (fieldResult == null) "Выберите результат и укажите показания счётчика" else fieldResult.missing(work)
            require(missing == null) { missing.orEmpty() }
        }
        val now = System.currentTimeMillis()
        val attachments = dao.draftAttachments(profileKey, application.id)
        require(attachments.none { it.state == "PREPARING" }) { "Фото ещё сохраняется. Подождите несколько секунд и отправьте снова" }
        // Снимок, который не удалось сохранить, не держит отчёт: файла нет, экран просит снять его ещё раз.
        val photos = attachments.filter { it.state !in setOf("REMOTE_READY", "IMPORT_FAILED") }
        // Фото прежней версии, уже дошедшие до сервера, входят и в новую. Заявку вернули на доработку — это новый отчёт с новыми фото.
        val sentBefore = if (application.completionReportState == "returned") emptyList() else {
            val previous = dao.lastReportPayload(profileKey, application.id)?.let(QueuedReport::decode)?.photoIds.orEmpty()
            val sent = attachments.filter { it.state == "REMOTE_READY" }.map { it.attachmentId }.toSet()
            previous.filter { it in sent }
        }
        val content = dao.metadata(seenKey(profileKey, application.id))?.let { runCatching { JSONObject(it) }.getOrNull() }
        val report = NewTaskReport(
            id = UUID.randomUUID().toString(), taskId = content?.optString("taskId").orEmpty(), text = normalized, fieldResult = fieldResult,
            photoIds = (photos.map { it.attachmentId } + sentBefore + keepPhotoIds).distinct().take(MAX_PHOTOS_PER_REPORT),
            seen = content?.optJSONObject("seen")?.toString().orEmpty(), performedAt = performedAt.coerceAtMost(now), composedAt = now,
        )
        val waiting = dao.unresolvedOperation(profileKey, application.id, KIND_COMPLETE)
        if (waiting != null && waiting.state in setOf(STATE_PENDING, STATE_SENDING, STATE_UNKNOWN) &&
            QueuedReport.decode(waiting.payload)?.let { QueuedReport.same(it, report) } == true) return waiting
        val completion = WorkerOutboxEntity(
            operationId = UUID.randomUUID().toString(), profileKey = profileKey, applicationId = application.id,
            kind = KIND_COMPLETE, payload = QueuedReport.encode(report), expectedStatus = application.status,
            attachmentId = null, state = STATE_PENDING, createdAt = now + 1, attempts = 0, error = null,
        )
        val photoOperations = photos.filter { it.attachmentId in report.photoIds }.map { attachment ->
            attachment to WorkerOutboxEntity(
                operationId = UUID.randomUUID().toString(), profileKey = profileKey, applicationId = application.id,
                kind = KIND_PHOTO, payload = report.id, expectedStatus = completion.expectedStatus,
                attachmentId = attachment.attachmentId, state = STATE_PENDING, createdAt = now + 2, attempts = 0, error = null,
            )
        }
        val draft = dao.draft(profileKey, application.id)
        database.withTransaction {
            dao.saveDraft(WorkerDraftEntity(profileKey, application.id, draft?.progressText.orEmpty(), normalized, (draft?.revision ?: 0) + 1, now))
            // Прежняя неотправленная версия отчёта заменяется новой вместе со своими фото.
            waiting?.let { dao.cancelReport(profileKey, application.id, it.operationId) }
            dao.insertOperation(completion)
            photoOperations.forEach { (attachment, operation) ->
                dao.queueAttachment(attachment.attachmentId, "QUEUED", operation.operationId, null)
                dao.insertOperation(operation)
            }
            if (photoOperations.isNotEmpty()) dao.insertDependencies(photoOperations.map { WorkerOutboxDependencyEntity(it.second.operationId, completion.operationId) })
        }
        return completion
    }

    suspend fun recoverInFlight(profileKey: String) = dao.recoverInFlight(profileKey)
    suspend fun nextReadyOperation(profileKey: String): WorkerOutboxEntity? = dao.nextReadyOperation(profileKey)
    suspend fun claim(operationId: String): Boolean = dao.claimOperation(operationId) == 1
    suspend fun operation(operationId: String): WorkerOutboxEntity? = dao.operation(operationId)
    suspend fun acknowledge(operation: WorkerOutboxEntity, application: WorkerApplication, photoId: Long? = null) =
        dao.acknowledge(operation, application.toCache(operation.profileKey), photoId).also { remember(operation.profileKey, application) }

    /** Отчёт или его фото на сервере. Карточку обновит следующая загрузка списка: бывшему исполнителю она уже не видна. */
    suspend fun acknowledgeReport(operation: WorkerOutboxEntity) {
        dao.updateOperation(operation.operationId, STATE_ACKED, operation.attempts, null)
        operation.attachmentId?.let { dao.updateAttachment(it, "REMOTE_READY", null, null) }
        if (operation.kind == KIND_COMPLETE) {
            dao.updatePayload(operation.operationId, ResidentPrivacy.stripReport(operation.payload))
            dao.cancelRefusedStart(operation.profileKey, operation.applicationId)
        }
    }

    /** Человек прочитал отказ и убрал строку. То, что ещё может уйти, и отчёты не трогаем. */
    suspend fun removeRefused(operationId: String) = database.withTransaction {
        val operation = dao.operation(operationId) ?: return@withTransaction
        if (PendingSummary.isRemovable(operation)) dao.updateOperation(operationId, STATE_CANCELLED, operation.attempts, null)
    }

    /** То же для назначения, решения по отчёту и команды раздела «Исполнители». Строку, которая ещё может уйти, не трогаем. true — убрали. */
    suspend fun removeRefusedStaff(profileKey: String, operationId: String): Boolean = database.withTransaction {
        val assignment = dao.pendingStaffAssignments(profileKey).firstOrNull { it.operationId == operationId && PendingSummary.isRemovable(it.error) }
        val review = dao.pendingCompletionReviews(profileKey).firstOrNull { it.operationId == operationId && PendingSummary.isRemovable(it.error) }
        val command = dao.pendingStaffCommands(profileKey).firstOrNull { it.operationId == operationId && PendingSummary.isRemovable(it.error) }
        assignment?.let { confirmStaffAssignment(it) }
        review?.let { confirmCompletionReview(it) }
        command?.let { dropStaffCommand(it) }
        assignment != null || review != null || command != null
    }

    /**
     * Очередь своей работы мастера: та же, что у работника, под тем же ключом человека. Отчёты и фото, остановленные
     * закончившимся входом, снова уходят. Возвращает ключ.
     */
    suspend fun openOwnWork(baseUrl: String, login: String, displayName: String): String {
        val key = saveProfile(baseUrl, login, displayName)
        releaseProfileAfterLogin(key)
        return key
    }

    /**
     * Человек вышел или вход закрыт: сохранённые списки и карточки стираем, из заявок убираем данные жителей (телефоны, квартиры, описания).
     * Набранные отчёты и фото ждут его следующего входа на этом телефоне.
     */
    suspend fun forgetSignedOut() {
        staffLists.clearAll()
        dao.forgetSentWords()
        dao.cachedProfiles().forEach { saveApplications(it, emptyList()) }
    }

    /** Свою заявку мастера передали или сняли: данные жителя убираем, отчёт с телефона всё равно уйдёт. */
    suspend fun ownWorkGone(workKey: String, applicationId: Long) {
        if (dao.application(workKey, applicationId)?.assignmentState == "ACTIVE") markApplicationRevoked(workKey, applicationId)
    }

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
        /** Ключ в offline_metadata: давно набранную заявку человек подтвердил. */
        private const val CONFIRMED = "confirmed:"
        /** Ключ в offline_metadata: что работник видел в заявке. */
        private const val SEEN_CONTENT = "seen_content:"
        /** Ключ в offline_metadata: чего ждёт отложенная заявка. */
        private const val TASK_WAIT = "task_wait:"
        /** Ключ в offline_metadata: телефон жителя, пока заявка у работника. */
        private const val RESIDENT_PHONE = "resident_phone:"
        const val STATE_CANCELLED = "CANCELLED"
        const val KIND_START = "START"
        const val KIND_PROGRESS = "PROGRESS"
        const val KIND_PHOTO = "PHOTO"
        const val KIND_COMPLETE = "COMPLETE"
        const val KIND_WAIT = "WAIT"
        const val KIND_RESUME = "RESUME"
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
        /** Предел `photoIds` в договоре ядра. */
        const val MAX_PHOTOS_PER_REPORT = 10
        /** Что принимает ядро (`putReportPhoto`). Остальное до сохранения переводит [PhotoPrep]. */
        val SUPPORTED_IMAGE_TYPES = setOf("image/jpeg", "image/png")

        private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
