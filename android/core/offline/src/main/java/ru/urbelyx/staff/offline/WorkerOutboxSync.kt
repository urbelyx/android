package ru.urbelyx.staff.offline

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.NewTaskReport
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.TaskReportsApi
import ru.urbelyx.staff.network.WaitReason
import ru.urbelyx.staff.network.WorkerApi
import ru.urbelyx.staff.network.WorkerApiException
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.network.WorkerPhotoUploadResult
import java.io.IOException
import java.util.concurrent.TimeUnit

interface WorkerSyncGateway {
    fun me(): String
    fun application(id: Long): ApplicationDetails
    fun start(id: Long, operationId: String): WorkerApplication
    /** [taskId] — UUID заявки, если телефон его помнит. null — запись принята, но карточка уже не видна. */
    fun progress(id: Long, operationId: String, text: String, taskId: String): WorkerApplication?
    /** Та же запись с временем, когда её набрали: она могла ждать связи. */
    fun progressWritten(id: Long, operationId: String, text: String, taskId: String, composedAt: Long): WorkerApplication? = progress(id, operationId, text, taskId)
    /** «Отложить»; без [reason] — «Продолжить». */
    fun wait(id: Long, operationId: String, reason: WaitReason?, until: String, note: String): WorkerApplication = throw UnsupportedOperationException()
    fun uploadPhoto(id: Long, operationId: String, mimeType: String, bytes: ByteArray): WorkerPhotoUploadResult
    fun complete(id: Long, operationId: String, text: String): WorkerApplication
    fun sendReport(id: Long, operationId: String, report: NewTaskReport)
    fun sendReportPhoto(reportId: String, photoId: String, mimeType: String, bytes: ByteArray)
}

private class WorkerApiSyncGateway(private val api: WorkerApi, private val reports: TaskReportsApi, private val token: String) : WorkerSyncGateway {
    override fun me(): String = api.me(token).login
    override fun application(id: Long) = api.application(token, id)
    override fun start(id: Long, operationId: String) = api.start(token, id, operationId)
    override fun progress(id: Long, operationId: String, text: String, taskId: String) = api.reportProgress(token, id, operationId, text, taskId)
    override fun progressWritten(id: Long, operationId: String, text: String, taskId: String, composedAt: Long) = api.reportProgress(token, id, operationId, text, taskId, composedAt)
    override fun wait(id: Long, operationId: String, reason: WaitReason?, until: String, note: String) =
        if (reason != null) api.waitTask(token, id, reason, until, note, operationId) else api.resumeTask(token, id, operationId)
    override fun uploadPhoto(id: Long, operationId: String, mimeType: String, bytes: ByteArray) = api.uploadPhoto(token, id, operationId, mimeType, bytes)
    // The queued payload is plain text or, for an electrician job, text with the field result (CompletionPayload).
    override fun complete(id: Long, operationId: String, text: String) = CompletionPayload.decode(text).let { (report, fieldResult) -> api.complete(token, id, operationId, report, fieldResult) }
    override fun sendReport(id: Long, operationId: String, report: NewTaskReport) { reports.send(token, id, operationId, report) }
    override fun sendReportPhoto(reportId: String, photoId: String, mimeType: String, bytes: ByteArray) { reports.sendPhoto(token, reportId, photoId, mimeType, bytes) }
}

/** Executes only commands whose current server state still permits the captured transition. */
class WorkerOutboxProcessor(
    private val repository: WorkerOfflineRepository,
    private val gateway: WorkerSyncGateway,
    private val profileKey: String,
    private val login: String,
) {
    suspend fun runPass(maxOperations: Int = 24): PassResult {
        try {
            if (repository.profile(profileKey)?.login?.equals(login, ignoreCase = true) != true) return PassResult.PROFILE_MISMATCH
            val liveLogin = gateway.me()
            if (!liveLogin.equals(login, ignoreCase = true)) return PassResult.PROFILE_MISMATCH
        } catch (failure: WorkerApiException) {
            if (failure.status == 426) return PassResult.RETRY
            if (failure.status == 401 || failure.status == 403) repository.blockProfile(profileKey, "Сессия отозвана или доступ изменён")
            return if (failure.status == 401 || failure.status == 403) PassResult.AUTH_BLOCKED else PassResult.RETRY
        } catch (_: IOException) {
            return PassResult.RETRY
        }
        // Do not rewrite even abandoned SENDING rows until Core confirms that
        // this client is allowed to sync; HTTP 426 must leave the outbox intact.
        repository.recoverInFlight(profileKey)

        for (pass in 0 until maxOperations) {
            val operation = repository.nextReadyOperation(profileKey) ?: return PassResult.COMPLETE
            if (isReport(operation)) {
                if (!sendReport(operation)) return PassResult.RETRY
                continue
            }
            val details = try {
                gateway.application(operation.applicationId)
            } catch (failure: WorkerApiException) {
                if (failure.signInClosed) return PassResult.RETRY
                when (failure.status) {
                    426 -> return PassResult.RETRY
                    // Вход проверен в начале прохода: 403 здесь — отказ в этой заявке. Остальные отчёты уходят дальше.
                    403 -> {
                        repository.updateState(operation, WorkerOfflineRepository.STATE_BLOCKED, "Не выполнено. ${failure.message}")
                        continue
                    }
                    401 -> {
                        repository.updateState(operation, WorkerOfflineRepository.STATE_BLOCKED_AUTH, "Сессия отозвана или доступ изменён")
                        repository.blockProfile(profileKey, "Сессия отозвана или доступ изменён")
                        return PassResult.AUTH_BLOCKED
                    }
                    404 -> {
                        repository.markApplicationRevoked(profileKey, operation.applicationId)
                        repository.updateState(operation, terminalUnknownState(operation), revokedOperationReason(failure, operation.kind))
                        continue
                    }
                    in 500..599 -> return PassResult.RETRY
                    else -> {
                        repository.updateState(operation, terminalUnknownState(operation), failure.message)
                        continue
                    }
                }
            } catch (_: IOException) {
                return PassResult.RETRY
            }

            val replayingUnknown = operation.state == WorkerOfflineRepository.STATE_UNKNOWN
            if (replayingUnknown && operation.kind == WorkerOfflineRepository.KIND_PHOTO) {
                val receipt = details.attachments.firstOrNull { it.clientOperationId == operation.operationId }
                if (receipt != null) {
                    if (repository.claim(operation.operationId)) {
                        val claimed = operation.copy(state = WorkerOfflineRepository.STATE_SENDING, attempts = operation.attempts + 1)
                        repository.acknowledge(claimed, details.application, receipt.id)
                    }
                    continue
                }
            }

            // The server receipts for START/COMPLETE are durable and
            // keyed by this UUID. UNKNOWN replays bypass the precondition only
            // to ask for that same receipt; the endpoint rechecks current ACL.
            if (!replayingUnknown && !isAllowedNow(operation, details.application)) {
                repository.updateState(
                    operation,
                    terminalUnknownState(operation),
                    if (isWait(operation)) "Не выполнено: заявка уже изменилась. Откройте её и решите заново." else "Статус заявки изменился; команда сохранена и требует сверки",
                )
                continue
            }

            if (!repository.claim(operation.operationId)) continue
            val claimed = operation.copy(state = WorkerOfflineRepository.STATE_SENDING, attempts = operation.attempts + 1)
            try {
                when (operation.kind) {
                    WorkerOfflineRepository.KIND_START -> {
                        val updated = gateway.start(operation.applicationId, operation.operationId)
                        repository.acknowledge(claimed, updated)
                    }
                    WorkerOfflineRepository.KIND_PHOTO -> {
                        val (attachment, bytes) = photoOf(operation)
                        val uploaded = gateway.uploadPhoto(operation.applicationId, operation.operationId, attachment.mimeType, bytes)
                        repository.acknowledge(claimed, details.application, uploaded.attachmentId)
                    }
                    WorkerOfflineRepository.KIND_COMPLETE -> {
                        val updated = gateway.complete(operation.applicationId, operation.operationId, operation.payload)
                        repository.acknowledge(claimed, updated)
                    }
                    WorkerOfflineRepository.KIND_WAIT, WorkerOfflineRepository.KIND_RESUME -> {
                        val asked = QueuedWait.decode(operation.payload) ?: throw IllegalStateException("Не удалось прочитать данные на телефоне")
                        repository.acknowledge(claimed, gateway.wait(operation.applicationId, operation.operationId, WaitReason.entries.firstOrNull { it.code == asked.reason }, asked.until, asked.note))
                    }
                    else -> {
                        repository.updateState(claimed, WorkerOfflineRepository.STATE_BLOCKED, "Неизвестный тип операции")
                        continue
                    }
                }
            } catch (failure: WorkerApiException) {
                when {
                    failure.status == 426 || failure.signInClosed -> {
                        // Core rejected the request before accepting this command. Restore
                        // the captured state and attempt count so the same UUID can retry.
                        repository.updateState(operation, operation.state, operation.error)
                        return PassResult.RETRY
                    }
                    failure.status == 403 -> {
                        repository.updateState(claimed, WorkerOfflineRepository.STATE_BLOCKED, "Не выполнено. ${failure.message}")
                        continue
                    }
                    failure.status == 401 -> {
                        repository.updateState(claimed, WorkerOfflineRepository.STATE_BLOCKED_AUTH, "Сессия отозвана или доступ изменён")
                        repository.blockProfile(profileKey, "Сессия отозвана или доступ изменён")
                        return PassResult.AUTH_BLOCKED
                    }
                    failure.status == 404 || failure.status == 409 -> {
                        repository.updateState(claimed, terminalUnknownState(operation), if (isWait(operation)) "Не выполнено. ${failure.message}" else "Сервер отклонил переход: требуется сверка карточки")
                        continue
                    }
                    failure.status in 500..599 -> {
                        repository.updateState(claimed, WorkerOfflineRepository.STATE_UNKNOWN, "Сервер не подтвердил результат; повтор будет с тем же UUID")
                        return PassResult.RETRY
                    }
                    else -> {
                        repository.updateState(claimed, WorkerOfflineRepository.STATE_BLOCKED, failure.message)
                        if (operation.kind == WorkerOfflineRepository.KIND_PHOTO) repository.updatePhotoState(claimed, "FAILED", failure.message)
                    }
                }
            } catch (_: IOException) {
                repository.updateState(claimed, WorkerOfflineRepository.STATE_UNKNOWN, "Ответ не получен; повтор будет с тем же UUID")
                if (operation.kind == WorkerOfflineRepository.KIND_PHOTO) repository.updatePhotoState(claimed, "UNKNOWN", "Результат загрузки не подтверждён")
                return PassResult.RETRY
            } catch (failure: Exception) {
                repository.updateState(claimed, WorkerOfflineRepository.STATE_BLOCKED, failure.message ?: "Локальная ошибка отправки")
                if (operation.kind == WorkerOfflineRepository.KIND_PHOTO) repository.updatePhotoState(claimed, "FAILED", failure.message)
            }
        }
        return if (repository.syncableCount(profileKey) == 0) PassResult.COMPLETE else PassResult.RETRY
    }

    /** Отчёт со своим номером, его фото и запись о ходе работ: что делать при любых изменениях заявки, решает ядро. */
    private fun isReport(op: WorkerOutboxEntity) = op.kind == WorkerOfflineRepository.KIND_PROGRESS ||
        op.kind == WorkerOfflineRepository.KIND_PHOTO && op.payload.isNotEmpty() || op.kind == WorkerOfflineRepository.KIND_COMPLETE && QueuedReport.decode(op.payload) != null

    /**
     * Отправить отчёт, фото отчёта или запись без проверки карточки: бывшему исполнителю она уже не видна, а отчёт он сдать может.
     * Отказать на телефоне нельзя: слова об опасности так и остались бы в нём.
     * Повтор безопасен всегда — номера отчёта и фото и ключ записи создаёт телефон. false — связи нет, попробуем позже.
     */
    private suspend fun sendReport(operation: WorkerOutboxEntity): Boolean {
        if (!repository.claim(operation.operationId)) return true
        val claimed = operation.copy(state = WorkerOfflineRepository.STATE_SENDING, attempts = operation.attempts + 1)
        val photo = operation.kind == WorkerOfflineRepository.KIND_PHOTO
        val note = operation.kind == WorkerOfflineRepository.KIND_PROGRESS
        suspend fun stop(state: String, reason: String?) {
            repository.updateState(claimed, state, reason)
            if (photo) repository.updatePhotoState(claimed, "FAILED", reason)
        }
        try {
            if (note) {
                val updated = gateway.progressWritten(operation.applicationId, operation.operationId, operation.payload, repository.taskId(profileKey, operation.applicationId), operation.createdAt)
                // Заявка уже не его: карточку в списке не воскрешаем.
                val mine = repository.cachedApplicationEntry(profileKey, operation.applicationId)?.assignmentState == "ACTIVE"
                if (updated != null && mine) { repository.acknowledge(claimed, updated); return true }
            } else if (photo) {
                val (attachment, bytes) = photoOf(operation)
                gateway.sendReportPhoto(operation.payload, attachment.attachmentId, attachment.mimeType, bytes)
            } else gateway.sendReport(operation.applicationId, operation.operationId, QueuedReport.decode(operation.payload)!!)
            repository.acknowledgeReport(claimed)
        } catch (failure: WorkerApiException) {
            when (if (failure.signInClosed) 401 else failure.status) {
                // Вход закончился, ждёт подтверждения или приложение пора обновить: отчёт ждёт как есть, причину разберёт начало следующего прохода.
                401, 426 -> { repository.updateState(operation, operation.state, operation.error); return false }
                408, 429, in 500..599 -> {
                    repository.updateState(claimed, WorkerOfflineRepository.STATE_UNKNOWN, "Сервер не подтвердил отчёт, отправим ещё раз")
                    return false
                }
                else -> {
                    // Слова об опасности ядро сохранило в заявке: запись дошла, «не отправлено» было бы неправдой. Отчёт с тем же признаком не принят.
                    if (note && failure.dangerHeard) repository.acknowledgeReport(claimed) else stop(WorkerOfflineRepository.STATE_CONFLICT, failure.message)
                    if (note && failure.status == 404) repository.markApplicationRevoked(profileKey, operation.applicationId)
                }
            }
        } catch (_: IOException) {
            repository.updateState(claimed, WorkerOfflineRepository.STATE_UNKNOWN, "Ответ не получен, отправим ещё раз")
            return false
        } catch (failure: Exception) {
            stop(WorkerOfflineRepository.STATE_BLOCKED, failure.message ?: "Не удалось прочитать данные на телефоне")
        }
        return true
    }

    private suspend fun photoOf(operation: WorkerOutboxEntity): Pair<WorkerAttachmentEntity, ByteArray> {
        val attachmentId = operation.attachmentId ?: throw IllegalStateException("У операции нет вложения")
        val attachment = repository.attachment(attachmentId) ?: throw IllegalStateException("Файл очереди не найден")
        val bytes = repository.attachmentStore.read(profileKey, attachmentId, attachment.encryptedPath)
        if (sha256(bytes) != attachment.sha256) throw IllegalStateException("Контрольная сумма фотографии не совпала")
        // Прежние сборки сохраняли HEIC и WebP как есть, ядро их не примет.
        if (attachment.mimeType !in WorkerOfflineRepository.SUPPORTED_IMAGE_TYPES) return attachment.copy(mimeType = PhotoPrep.JPEG) to PhotoPrep.toJpeg(bytes)
        return attachment to bytes
    }

    private fun isWait(op: WorkerOutboxEntity) = op.kind in setOf(WorkerOfflineRepository.KIND_WAIT, WorkerOfflineRepository.KIND_RESUME)

    private fun isAllowedNow(op: WorkerOutboxEntity, app: WorkerApplication): Boolean {
        if (isWait(op)) return QueuedWait.decode(op.payload)?.stillFits(app) == true
        if (app.status != op.expectedStatus) return false
        return when (op.kind) {
            WorkerOfflineRepository.KIND_START -> app.status in setOf("new", "needs_clarification")
            WorkerOfflineRepository.KIND_PHOTO -> app.status in setOf("new", "in_progress", "needs_clarification")
            WorkerOfflineRepository.KIND_COMPLETE -> app.status == "in_progress"
            else -> false
        }
    }

    private fun terminalUnknownState(op: WorkerOutboxEntity) =
        if (op.state == WorkerOfflineRepository.STATE_UNKNOWN || op.state == WorkerOfflineRepository.STATE_SENDING) {
            WorkerOfflineRepository.STATE_RECONCILE
        } else {
            WorkerOfflineRepository.STATE_CONFLICT
        }

    private fun sha256(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }
}

enum class PassResult { COMPLETE, RETRY, AUTH_BLOCKED, PROFILE_MISMATCH }

class WorkerOutboxSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        OfflineDatabase.prepare(applicationContext)
        val profileKey = inputData.getString(KEY_PROFILE) ?: return Result.failure()
        val vault = SessionVault(applicationContext)
        val token = vault.read() ?: return Result.success()
        val baseUrl = vault.readBaseUrl()
        val login = inputData.getString(KEY_LOGIN) ?: return Result.failure()
        // Мастер отправляет отчёты о своей работе этой же очередью: у входа сотрудника отдельного ключа работника нет,
        // а чей вход на самом деле, перед отправкой сверяет сам проход (runPass).
        val signedInHere = vault.readAccountType() == "staff" || vault.readProfileKey() == profileKey
        if (!signedInHere || WorkerOfflineRepository(applicationContext).profileKey(baseUrl, login) != profileKey) return Result.success()
        val api = runCatching { WorkerApi(baseUrl) }.getOrNull() ?: return Result.success()
        val repository = WorkerOfflineRepository(applicationContext)
        val profile = repository.profile(profileKey) ?: return Result.success()
        if (!profile.baseUrl.equals(baseUrl.trim().trimEnd('/'), ignoreCase = true) || !profile.login.equals(login, ignoreCase = true)) return Result.success()
        val processor = WorkerOutboxProcessor(repository, WorkerApiSyncGateway(api, TaskReportsApi(baseUrl), token), profileKey, login)
        return when (processor.runPass()) {
            PassResult.COMPLETE, PassResult.AUTH_BLOCKED, PassResult.PROFILE_MISMATCH -> Result.success()
            PassResult.RETRY -> Result.retry()
        }
    }

    companion object {
        private const val KEY_PROFILE = "profile_key"
        private const val KEY_LOGIN = "profile_login"

        fun enqueue(context: Context, profileKey: String, login: String) = enqueue(context, profileKey, login, ExistingWorkPolicy.KEEP)

        /** «Отправить» в окне очереди: сразу, без паузы после прошлых неудач. Вызывать не из главного потока. */
        fun sendNow(context: Context, profileKey: String, login: String) {
            val manager = WorkManager.getInstance(context.applicationContext)
            val states = manager.getWorkInfosForUniqueWork("worker-outbox-$profileKey").get().map { it.state }
            enqueue(context, profileKey, login, manualSyncPolicy(states))
        }

        private fun enqueue(context: Context, profileKey: String, login: String, policy: ExistingWorkPolicy) {
            val request = OneTimeWorkRequestBuilder<WorkerOutboxSyncWorker>()
                .setInputData(Data.Builder().putString(KEY_PROFILE, profileKey).putString(KEY_LOGIN, login).build())
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, firstRetryPauseMs(), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork("worker-outbox-$profileKey", policy, request)
        }
    }
}

/**
 * Причина для неотправленного действия, когда заявка больше недоступна. Если Core сказал, кому передана заявка
 * и кто решил, — показываем это (решение владельца 27.11.2026), а не технический текст.
 */
internal fun revokedOperationReason(failure: WorkerApiException, kind: String = WorkerOfflineRepository.KIND_COMPLETE): String =
    if (failure.isApplicationTransferred && failure.message.isNotBlank()) failure.message.trim() +
        when (kind) {
            WorkerOfflineRepository.KIND_START -> " Начало работы не отмечено."
            WorkerOfflineRepository.KIND_WAIT, WorkerOfflineRepository.KIND_RESUME -> " Откладывать её больше не нужно."
            else -> " Ваш отчёт не отправлен и сохранён на телефоне."
        }
    else "Заявка недоступна текущему профилю; проверьте назначение"
