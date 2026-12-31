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
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.StaffMobileApi
import ru.urbelyx.staff.network.WorkerApiException
import java.io.IOException
import java.util.concurrent.TimeUnit

/*
 * Offline by default for every role (android/docs/ui-direction.md): staff commands — assignment and
 * completion review — are stored with a stable Idempotency-Key before the first attempt and are sent
 * in the background once the network is back, exactly like the worker outbox. A refusal from Core is
 * kept with a plain reason instead of being dropped.
 */

interface StaffSyncGateway {
    fun meUserId(): Long
    fun assign(applicationId: Long, assigneeUserId: Long, operationId: String)
    /** Назначение с версией заявки, которую видел человек: если её с тех пор изменили, ядро ответит 409. */
    fun assignSeen(applicationId: Long, assigneeUserId: Long, operationId: String, seenVersion: Int?) = assign(applicationId, assigneeUserId, operationId)
    fun review(applicationId: Long, reportId: Long, decision: String, note: String, operationId: String)
    /** Решение по отчёту с версией карточки, которую видел человек: появилась опасность — ядро ответит 409. */
    fun reviewSeen(applicationId: Long, reportId: Long, decision: String, note: String, operationId: String, seenVersion: Int?) =
        review(applicationId, reportId, decision, note, operationId)
    /** «Да / Нет» по подсказке ИИ. Ответ accepted / rejected / outdated одинаково завершает команду. */
    fun decideAi(suggestionId: Long, accept: Boolean) {}
    /** Команда раздела модуля с её ключом повтора. */
    fun command(method: String, path: String, body: String, operationId: String) {}
}

/** Storage seen by the processor; implemented by [WorkerOfflineRepository], faked in JVM tests. */
interface StaffPendingStore {
    suspend fun pendingAssignments(profileKey: String): List<PendingStaffAssignmentEntity>
    suspend fun pendingReviews(profileKey: String): List<PendingCompletionReviewEntity>
    suspend fun clearAssignment(operation: PendingStaffAssignmentEntity)
    suspend fun failAssignment(operation: PendingStaffAssignmentEntity, reason: String)
    suspend fun clearReview(operation: PendingCompletionReviewEntity)
    suspend fun failReview(operation: PendingCompletionReviewEntity, reason: String)
    suspend fun pendingAiDecisions(profileKey: String): List<PendingAiDecisionEntity> = emptyList()
    suspend fun clearAiDecision(decision: PendingAiDecisionEntity) {}
    suspend fun pendingCommands(profileKey: String): List<PendingStaffCommandEntity> = emptyList()
    suspend fun clearCommand(command: PendingStaffCommandEntity) {}
    suspend fun failCommand(command: PendingStaffCommandEntity, reason: String) {}
    /** Версия заявки на момент, когда человек сделал назначение или решил по отчёту (без сети); null — неизвестна. */
    suspend fun seenVersion(operationId: String): Int? = null
}

class StaffCommandProcessor(
    private val store: StaffPendingStore,
    private val gateway: StaffSyncGateway,
    private val profileKey: String,
    private val expectedUserId: Long,
) {
    suspend fun runPass(): PassResult {
        try {
            if (gateway.meUserId() != expectedUserId) return PassResult.PROFILE_MISMATCH
        } catch (failure: WorkerApiException) {
            return if (failure.status == 401 || failure.status == 403) PassResult.AUTH_BLOCKED else PassResult.RETRY
        } catch (_: IOException) {
            return PassResult.RETRY
        }
        for (operation in store.pendingAssignments(profileKey).filter { it.error == null }) {
            when (val outcome = send { gateway.assignSeen(operation.applicationId, operation.assigneeUserId, operation.operationId, store.seenVersion(operation.operationId)) }) {
                Outcome.Done -> store.clearAssignment(operation)
                is Outcome.Refused -> store.failAssignment(operation, outcome.reason)
                Outcome.Retry -> return PassResult.RETRY
                Outcome.AuthBlocked -> return PassResult.AUTH_BLOCKED
            }
        }
        for (operation in store.pendingReviews(profileKey).filter { it.error == null }) {
            when (val outcome = send { gateway.reviewSeen(operation.applicationId, operation.reportId, operation.decision, operation.note, operation.operationId, store.seenVersion(operation.operationId)) }) {
                Outcome.Done -> store.clearReview(operation)
                is Outcome.Refused -> store.failReview(operation, outcome.reason)
                Outcome.Retry -> return PassResult.RETRY
                Outcome.AuthBlocked -> return PassResult.AUTH_BLOCKED
            }
        }
        // A refused answer (404, 409 already decided by someone else) is final too: nothing to keep for the employee.
        for (decision in store.pendingAiDecisions(profileKey)) {
            when (send { gateway.decideAi(decision.suggestionId, decision.accept) }) {
                Outcome.Done, is Outcome.Refused -> store.clearAiDecision(decision)
                Outcome.Retry -> return PassResult.RETRY
                Outcome.AuthBlocked -> return PassResult.AUTH_BLOCKED
            }
        }
        for (command in store.pendingCommands(profileKey).filter { it.error == null }) {
            when (val outcome = send { gateway.command(command.method, command.path, command.body, command.operationId) }) {
                Outcome.Done -> store.clearCommand(command)
                is Outcome.Refused -> store.failCommand(command, outcome.reason)
                Outcome.Retry -> return PassResult.RETRY
                Outcome.AuthBlocked -> return PassResult.AUTH_BLOCKED
            }
        }
        return PassResult.COMPLETE
    }

    private sealed interface Outcome {
        data object Done : Outcome
        data object Retry : Outcome
        data object AuthBlocked : Outcome
        data class Refused(val reason: String) : Outcome
    }

    private inline fun send(block: () -> Unit): Outcome = try {
        block(); Outcome.Done
    } catch (_: IOException) {
        Outcome.Retry
    } catch (failure: WorkerApiException) {
        if (failure.signInClosed) Outcome.Retry
        else when (failure.status) {
            // 426: the app must update first; the command stays untouched and is sent after the update.
            426, 408, 429 -> Outcome.Retry
            in 500..599 -> Outcome.Retry
            401 -> Outcome.AuthBlocked
            // Вход проверен в начале прохода (meUserId): 403 здесь — отказ именно в этом действии («Свою работу принять нельзя»,
            // права закончились). Остальные назначения и решения уходят дальше. Об услышанной опасности ядро пишет в самом сообщении.
            403 -> Outcome.Refused("Не выполнено. ${failure.message}")
            404 -> Outcome.Refused("Заявка больше недоступна вашему профилю" + failure.aboutDanger?.let { ". $it" }.orEmpty())
            409 -> Outcome.Refused("Не выполнено: заявка уже изменилась. ${failure.message}".trim())
            else -> Outcome.Refused("Сервер не принял действие: ${failure.message}")
        }
    }
}

class StaffCommandSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        OfflineDatabase.prepare(applicationContext)
        val profileKey = inputData.getString(KEY_PROFILE) ?: return Result.failure()
        val userId = inputData.getLong(KEY_USER, -1).takeIf { it > 0 } ?: return Result.failure()
        val appVersion = inputData.getString(KEY_VERSION) ?: return Result.failure()
        val vault = SessionVault(applicationContext)
        if (vault.readAccountType() != "staff") return Result.success()
        val token = vault.read() ?: return Result.success()
        val baseUrl = vault.readBaseUrl()
        val repository = WorkerOfflineRepository(applicationContext)
        // The session on the phone must still belong to the employee who queued the commands.
        if (runCatching { repository.staffProfileKey(baseUrl, userId) }.getOrNull() != profileKey) return Result.success()
        val api = runCatching { StaffMobileApi(baseUrl, appVersionName = appVersion) }.getOrNull() ?: return Result.success()
        val gateway = object : StaffSyncGateway {
            override fun meUserId() = api.me(token).id
            override fun assign(applicationId: Long, assigneeUserId: Long, operationId: String) { api.assign(token, applicationId, assigneeUserId, operationId) }
            override fun assignSeen(applicationId: Long, assigneeUserId: Long, operationId: String, seenVersion: Int?) {
                api.assign(token, applicationId, assigneeUserId, operationId, seenVersion)
            }
            override fun review(applicationId: Long, reportId: Long, decision: String, note: String, operationId: String) {
                api.reviewCompletion(token, applicationId, reportId, decision, note, operationId)
            }
            override fun reviewSeen(applicationId: Long, reportId: Long, decision: String, note: String, operationId: String, seenVersion: Int?) {
                api.reviewCompletion(token, applicationId, reportId, decision, note, operationId, seenVersion)
            }
            override fun decideAi(suggestionId: Long, accept: Boolean) { api.decideAiSuggestion(token, suggestionId, accept) }
            override fun command(method: String, path: String, body: String, operationId: String) {
                api.command(token, method, path, body.takeIf { it.isNotBlank() }?.let { org.json.JSONObject(it) }, operationId)
            }
        }
        return when (StaffCommandProcessor(repository, gateway, profileKey, userId).runPass()) {
            PassResult.COMPLETE, PassResult.AUTH_BLOCKED, PassResult.PROFILE_MISMATCH -> Result.success()
            PassResult.RETRY -> Result.retry()
        }
    }

    companion object {
        private const val KEY_PROFILE = "profile_key"
        private const val KEY_USER = "user_id"
        private const val KEY_VERSION = "app_version"

        /** Safe to call after every staff action: unique per profile, waits for the network, retries with backoff. */
        fun enqueue(context: Context, profileKey: String, userId: Long, appVersionName: String) =
            enqueue(context, profileKey, userId, appVersionName, ExistingWorkPolicy.KEEP)

        /** «Отправить» в окне очереди: сразу, без паузы после прошлых неудач. Вызывать не из главного потока. */
        fun sendNow(context: Context, profileKey: String, userId: Long, appVersionName: String) {
            val states = WorkManager.getInstance(context.applicationContext).getWorkInfosForUniqueWork("staff-commands-$profileKey").get().map { it.state }
            enqueue(context, profileKey, userId, appVersionName, manualSyncPolicy(states))
        }

        private fun enqueue(context: Context, profileKey: String, userId: Long, appVersionName: String, policy: ExistingWorkPolicy) {
            val request = OneTimeWorkRequestBuilder<StaffCommandSyncWorker>()
                .setInputData(Data.Builder().putString(KEY_PROFILE, profileKey).putLong(KEY_USER, userId).putString(KEY_VERSION, appVersionName).build())
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork("staff-commands-$profileKey", policy, request)
        }
    }
}
