package ru.urbelyx.staff.offline

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.WorkerApi
import ru.urbelyx.staff.network.WorkerApiException
import java.util.concurrent.TimeUnit

/**
 * Выход, о котором ядро ещё не знает. Без связи человек выходил только на телефоне, а в ядре его вход оставался живым.
 * Ключ входа лежит зашифрованным отдельно от текущего входа и стирается, как только ядро ответило.
 */
class PendingSignOuts(context: Context) {
    private val app = context.applicationContext
    private val vault = SessionVault(app)
    private val preferences = app.getSharedPreferences("pending_sign_out", Context.MODE_PRIVATE)

    data class Entry(val id: String, val token: String, val baseUrl: String)

    /** Запомнить до первой попытки: приложение могут закрыть посреди выхода. */
    fun add(token: String, baseUrl: String): String? = runCatching {
        val id = java.util.UUID.randomUUID().toString()
        preferences.edit().putString(id, vault.seal("$baseUrl\n$token")).commit()
        id
    }.getOrNull()

    fun remove(id: String) { preferences.edit().remove(id).commit() }

    fun all(): List<Entry> = preferences.all.mapNotNull { (id, sealed) ->
        val parts = (sealed as? String)?.let(vault::unseal)?.split("\n")
        if (parts?.size == 2) Entry(id, parts[1], parts[0]) else { remove(id); null }
    }

    companion object {
        /** Ядро ответило: вход закрыт или его уже нет. Сбой ядра и «слишком часто» — повторить. */
        fun settled(failure: Exception?): Boolean =
            failure == null || failure is WorkerApiException && failure.status < 500 && failure.status != 429 && failure.status != 408
    }
}

/** Досылает выход, когда связь появилась. */
class SignOutWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val pending = PendingSignOuts(applicationContext)
        var left = false
        for (entry in pending.all()) {
            val failure = try { WorkerApi(entry.baseUrl).logout(entry.token); null } catch (failure: Exception) { failure }
            if (PendingSignOuts.settled(failure)) pending.remove(entry.id) else left = true
        }
        return if (left) Result.retry() else Result.success()
    }

    companion object {
        private const val UNIQUE = "staff-sign-out"

        /** Первая попытка — сразу из приложения, эта — через [delaySeconds], если та не удалась или приложение закрыли. */
        fun schedule(context: Context, delaySeconds: Long = 30) {
            runCatching { WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SignOutWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                    .build()) }
        }
    }
}
