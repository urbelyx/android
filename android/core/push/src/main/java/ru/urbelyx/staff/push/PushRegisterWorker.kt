package ru.urbelyx.staff.push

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
import java.util.concurrent.TimeUnit

/** DONE — привязали или повтором не помочь; AGAIN — помешала связь, сбой ядра или Google. */
internal enum class PushAttempt { DONE, AGAIN }

/**
 * Повторяет привязку телефона к входу. Раньше одна неудача при входе оставляла телефон без мгновенных уведомлений
 * до перезапуска приложения, и человек об этом не знал.
 */
class PushRegisterWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val vault = SessionVault(applicationContext)
        val token = vault.read() ?: return Result.success()
        val baseUrl = vault.readBaseUrl().ifBlank { return Result.success() }
        val attempt = StaffPush.tryRegister(applicationContext, baseUrl, token, vault.readAccountType(), StaffPush.appVersion(applicationContext))
        return if (attempt == PushAttempt.AGAIN && runAttemptCount < MAX_TRIES) Result.retry() else Result.success()
    }

    companion object {
        private const val UNIQUE = "staff-push-register"
        /** Паузы 30 с, 1 мин, 1,5 мин… — около десяти часов. На телефоне без сервисов Google дальше пробовать незачем, пока не откроют приложение. */
        private const val MAX_TRIES = 48

        fun schedule(context: Context) {
            runCatching { WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<PushRegisterWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInitialDelay(20, TimeUnit.SECONDS)
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                    .build()) }
        }

        fun cancel(context: Context) { runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE) } }
    }
}
