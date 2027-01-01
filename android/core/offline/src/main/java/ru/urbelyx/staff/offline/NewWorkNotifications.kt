package ru.urbelyx.staff.offline

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ru.urbelyx.staff.brand.Brand
import ru.urbelyx.staff.brand.R as BrandR
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.StaffMobileApi
import ru.urbelyx.staff.network.WorkerApi
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/*
 * Notifications about new work, without third-party push services: the app checks Core in the background
 * (WorkManager, every 15 minutes — the Android minimum) and right away when it is opened.
 * - worker: an offered application (accept or decline); a newly assigned application; a report returned for rework (rings again on every new return);
 * - head of a ЖЭУ (can assign / review): a new application without an assignee, a report waiting for review;
 * - anyone the core calls with a signal (emergency, overdue, unknown topic): rings again on every repeat until someone accepts;
 * - staff with the `ai` module: a new AI suggestion for an application.
 * The first check after sign-in only remembers what is already there, so old items never ring.
 * On the lock screen only "Новая заявка" is shown, without the address.
 * With instant push (core:push) this check stays as the fallback: an event already shown by push is marked delivered
 * and does not ring again here; both paths use the same notification id, so one replaces the other.
 */

/**
 * One thing that may deserve a notification. [key] is stable across checks, e.g. "assigned:101".
 * [lockText] is the only line shown on the lock screen: no address, no names.
 * [covers] — the key of a plain item about the same event: it stays remembered but does not ring next to this one.
 */
data class WorkItem(val key: String, val title: String, val text: String, val lockText: String = "Новая заявка", val covers: Set<String> = emptySet(), val notificationKey: String = key)

/** Pure decision: what is new since the last check. A null [seen] means the first check after sign-in. */
object NewWorkDetector {
    data class Result(val toNotify: List<WorkItem>, val seen: Set<String>)

    fun detect(seen: Set<String>?, current: List<WorkItem>): Result {
        val keys = current.mapTo(linkedSetOf()) { it.key }
        if (seen == null) return Result(emptyList(), keys)
        val covered = current.flatMapTo(mutableSetOf()) { it.covers }
        return Result(current.filter { it.key !in seen && it.key !in covered }.distinctBy { it.key }, keys)
    }

    /** Заявки работника, которых больше нет в его списке. */
    fun gone(before: Set<String>?, current: Set<String>): Set<String> =
        before.orEmpty().filterTo(mutableSetOf()) { it !in current && (it.startsWith("assigned:") || it.startsWith("returned:")) }
}

internal object WorkItems {
    /**
     * Показывается не больше пяти уведомлений, остальные — строкой «Ещё N». Поэтому сначала срочные и с ближайшим
     * сроком (просроченные — первыми), иначе при пачке заявок просроченная могла уйти в «Ещё N».
     */
    fun worker(applications: List<ru.urbelyx.staff.network.WorkerApplication>) = applications.sortedWith(urgentFirst).map {
        WorkItem("assigned:${it.id}", "Новая заявка ${it.publicNumber}", listOf(it.topic, it.address).filter(String::isNotBlank).joinToString(" · "))
    } + returned(applications)

    /**
     * A report sent back for rework. The key exists only while the application is in that state, so after the worker
     * resends the report it leaves the seen set and a second return rings again.
     */
    private val urgentFirst = compareBy<ru.urbelyx.staff.network.WorkerApplication>(
        { if (ru.urbelyx.staff.network.StaffPriority.isEmergency(it.priority)) 0 else if (ru.urbelyx.staff.network.StaffPriority.isUrgent(it.priority)) 1 else 2 },
        { dueMillis(it.dueAt) ?: Long.MAX_VALUE },
    )

    private fun dueMillis(value: String): Long? = runCatching { java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { java.time.Instant.parse(value).toEpochMilli() }.getOrNull()

    fun returned(applications: List<ru.urbelyx.staff.network.WorkerApplication>) = applications
        .filter { it.completionReportState in RETURNED || it.status in RETURNED }
        .map { WorkItem("returned:${it.id}", "Отчёт вернули ${it.publicNumber}", listOf(it.topic, it.address).filter(String::isNotBlank).joinToString(" · "), "Отчёт вернули на доработку") }

    /**
     * Сигналы, которые никто не принял. На случай, если уведомление через push не дошло. Адреса на заблокированном экране нет.
     */
    fun signals(signals: List<ru.urbelyx.staff.network.StaffSignal>, personId: String) = signals
        .sortedBy { if (it.kind == "emergency") 0 else 1 }
        .mapNotNull { signal ->
            val key = signal.alertKey(personId) ?: return@mapNotNull null
            val head = SIGNAL_TITLES[signal.kind] ?: "Требует внимания"
            WorkItem(key, head + signal.taskNumber?.let { " №$it" }.orEmpty(), listOf(signal.title, signal.address).filter(String::isNotBlank).joinToString(" · "), head,
                covers = signal.taskNumber?.let { setOf("unassigned:$it", "review:$it") }.orEmpty(), notificationKey = "signal:${signal.id}")
        }

    private val SIGNAL_TITLES = mapOf("emergency" to "Похоже на аварию", "overdue" to "Заявка просрочена", "not_taken" to "Заявку никто не взял",
        "unclassified" to "Нужно разобрать заявку", "review" to "Примите работу", "not_accepted" to "Исполнители не приняли заявку", "needs_manual" to "Назначьте исполнителя",
        "report_confirm" to "Подтвердите отчёт", "report_review" to "Отчёт ждёт решения", "transfer_request" to "Вам передают заявку", "transfer_dispute" to "Передачу не приняли",
        "outage_check" to "Уточните отключение", "unparsed" to "Сообщение жителя не разобрано")

    fun aiSuggestions(suggestions: List<ru.urbelyx.staff.network.AiSuggestion>) = suggestions.map {
        WorkItem("ai:${it.id}", "Подсказка ИИ ${it.applicationNumber}", listOf(it.title, it.text).filter(String::isNotBlank).joinToString(" · "), "Подсказка по заявке")
    }

    /** Предложенная заявка (свободные в очереди службы не звонят). Тот же ключ у push «offer»: отклик на одном пути гасит другой. */
    fun offers(offers: List<ru.urbelyx.staff.network.WorkerOffer>) = offers.filterNot { it.expired || it.free }.map {
        WorkItem("offer:${it.number}", "Вам предложена заявка №${it.number}", it.topic, "Предложена заявка")
    }

    private val RETURNED = setOf("returned", "needs_clarification")

    fun unassigned(applications: List<ru.urbelyx.staff.network.ForemanApplication>) = applications
        // Пока ядро само предлагает заявку исполнителям или ждёт смены, начальника не зовём.
        .filter { it.assigneeUserId == null && it.dispatch.isEmpty() && it.status !in setOf("closed", "completed", "awaiting_review") }
        .map { WorkItem("unassigned:${it.id}", "Заявка без исполнителя ${it.publicNumber}", listOf(it.topic, it.address).filter(String::isNotBlank).joinToString(" · ")) }

    fun reports(applications: List<ru.urbelyx.staff.network.ForemanApplication>) = applications
        .filter { it.status == "awaiting_review" }
        .map { WorkItem("review:${it.id}", "Отчёт на проверку ${it.publicNumber}", listOf(it.assigneeName, it.topic).filter(String::isNotBlank).joinToString(" · ")) }
}

class NewWorkCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val vault = SessionVault(applicationContext)
        val token = vault.read() ?: run { cancel(applicationContext); return Result.success() }
        val baseUrl = vault.readBaseUrl().ifBlank { return Result.success() }
        val version = inputData.getString(KEY_VERSION) ?: VERSION_UNKNOWN
        val (profile, items) = try {
            if (vault.readAccountType() == "staff") staffItems(baseUrl, token, version) else workerItems(baseUrl, token, version)
        } catch (failure: Exception) {
            // No network or a refused session: try again on the next run, never ring about errors.
            return Result.success()
        }
        val store = SeenStore(applicationContext)
        val before = store.read(profile)
        val result = NewWorkDetector.detect(before, items)
        store.write(profile, result.seen)
        val deliveredStore = DeliveredStore(applicationContext)
        val delivered = deliveredStore.read()
        val toNotify = result.toNotify.filter { it.key !in delivered }
        // A key that left the list (report resent, application closed) is forgotten, so a second return rings again.
        deliveredStore.retain(result.seen)
        // Заявку забрали: уведомление с её адресом в шторке больше не висит.
        NewWorkDetector.gone(before, result.seen).forEach { NotificationManagerCompat.from(applicationContext).cancel(it.hashCode()) }
        if (toNotify.isNotEmpty()) notify(applicationContext, toNotify)
        return Result.success()
    }

    private suspend fun workerItems(baseUrl: String, token: String, version: String): Pair<String, List<WorkItem>> {
        val api = WorkerApi(baseUrl, appVersionName = version)
        val me = api.me(token)
        val applications = api.applications(token)
        // Заявку могли передать, пока приложение закрыто: данные жителя уходят с телефона без его открытия.
        SessionVault(applicationContext).readProfileKey()?.let { key ->
            runCatching { WorkerOfflineRepository(applicationContext).saveApplications(key, applications) }
        }
        return "worker:${me.login}" to WorkItems.signals(signalsApi(baseUrl, version).mine(token), me.login) +
            WorkItems.offers(api.offers(token)) + WorkItems.worker(applications)
    }

    private fun staffItems(baseUrl: String, token: String, version: String): Pair<String, List<WorkItem>> {
        val api = StaffMobileApi(baseUrl, appVersionName = version)
        val me = api.me(token)
        val canAssign = "application.update" in me.capabilities && "queue.read" in me.capabilities
        val canReview = "application.completion_review" in me.capabilities
        // Сигналы первыми: показываем не больше пяти, и память «уже видел» тоже не бесконечна.
        val items = WorkItems.signals(signalsApi(baseUrl, version).mine(token), me.login).toMutableList()
        if (canAssign || canReview) {
            for (department in api.departments(token).take(MAX_DEPARTMENTS)) {
                val here = me.capabilitiesIn(department.id)
                if (canAssign && "application.update" in here) items += WorkItems.unassigned(api.wholeQueue(token, department.id, "new").items)
                if (canReview && "application.completion_review" in here) items += WorkItems.reports(api.wholeQueue(token, department.id, "awaiting_review").items)
            }
        }
        if (me.hasModule("ai")) items += WorkItems.aiSuggestions(api.aiSuggestions(token))
        return "staff:${me.id}" to items
    }

    private fun signalsApi(baseUrl: String, version: String) = ru.urbelyx.staff.network.SignalsApi(baseUrl, version)

    private class SeenStore(context: Context) {
        private val prefs = context.getSharedPreferences("urbelyx-staff-new-work", Context.MODE_PRIVATE)
        // The profile is hashed so the login itself is not written next to the list.
        private fun key(profile: String) = "seen:" + MessageDigest.getInstance("SHA-256").digest(profile.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
        fun read(profile: String): Set<String>? = prefs.getStringSet(key(profile), null)?.toSet()
        fun write(profile: String, seen: Set<String>) { prefs.edit().putStringSet(key(profile), seen.take(MAX_SEEN).toSet()).apply() }
    }

    /** Keys already shown by push ("assigned:101"); application ids are unique on the server, so no profile is needed. */
    private class DeliveredStore(context: Context) {
        private val prefs = context.getSharedPreferences("urbelyx-staff-new-work", Context.MODE_PRIVATE)
        fun read(): Set<String> = prefs.getStringSet(KEY_DELIVERED, null)?.toSet().orEmpty()
        fun add(key: String) { prefs.edit().putStringSet(KEY_DELIVERED, (read().toList().takeLast(MAX_SEEN - 1) + key).toSet()).apply() }
        fun retain(current: Set<String>) { prefs.edit().putStringSet(KEY_DELIVERED, read().filterTo(mutableSetOf()) { it in current }).apply() }
    }

    companion object {
        private const val KEY_DELIVERED = "push-delivered"
        private const val UNIQUE_PERIODIC = "staff-new-work-periodic"
        private const val UNIQUE_NOW = "staff-new-work-now"
        private const val KEY_VERSION = "app_version"
        private const val VERSION_UNKNOWN = "0.0.0"
        private const val CHANNEL_ID = "new-work"
        private const val MAX_DEPARTMENTS = 10
        private const val MAX_SEEN = 500
        private const val MAX_SHOWN = 5

        /** Call when a session is active: periodic check every 15 minutes plus one check right now. */
        fun schedule(context: Context, appVersionName: String) {
            val data = androidx.work.Data.Builder().putString(KEY_VERSION, appVersionName).build()
            val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            val manager = WorkManager.getInstance(context.applicationContext)
            manager.enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<NewWorkCheckWorker>(15, TimeUnit.MINUTES).setConstraints(online).setInputData(data).build(),
            )
            manager.enqueueUniqueWork(
                UNIQUE_NOW, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<NewWorkCheckWorker>().setConstraints(online).setInputData(data).build(),
            )
        }

        /** Push already showed this event: the background check must not ring for it again. */
        fun markDelivered(context: Context, key: String) { DeliveredStore(context.applicationContext).add(key) }

        /** Предложение закрыто (принял, отказался, взял другой): убрать его уведомление, каким бы путём оно ни пришло. */
        fun dismissOffer(context: Context, number: Long) =
            NotificationManagerCompat.from(context.applicationContext).cancel("offer:$number".hashCode())

        fun cancel(context: Context) {
            val manager = WorkManager.getInstance(context.applicationContext)
            manager.cancelUniqueWork(UNIQUE_PERIODIC)
            manager.cancelUniqueWork(UNIQUE_NOW)
        }

        private fun notify(context: Context, items: List<WorkItem>) {
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val manager = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Новые заявки", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Новые назначенные заявки и отчёты на проверку"
                })
            }
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
            val icon = BrandR.drawable.ic_stat_brand
            val colour = context.getColor(BrandR.color.staff_brand_notification)
            val compat = NotificationManagerCompat.from(context)
            // Шторка ставит выше то, что пришло позже: самые срочные отправляем последними, чтобы они были сверху.
            items.take(MAX_SHOWN).asReversed().forEach { item ->
                // The lock screen shows only a neutral line; the address is visible after unlocking.
                val public = NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(icon).setColor(colour).setContentTitle(Brand.NAME).setContentText(item.lockText).build()
                val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(icon)
                    .setColor(colour)
                    .setContentTitle(item.title)
                    .setContentText(item.text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(item.text))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(public)
                    .setAutoCancel(true)
                    .apply { if (open != null) setContentIntent(open) }
                    .build()
                try { compat.notify(item.notificationKey.hashCode(), notification) } catch (_: SecurityException) { }
            }
            if (items.size > MAX_SHOWN) {
                val summary = NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(icon).setColor(colour)
                    .setContentTitle("Ещё ${items.size - MAX_SHOWN} новых").setContentText("Откройте приложение, чтобы увидеть все")
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(
                        NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(icon).setColor(colour).setContentTitle(Brand.NAME).setContentText("Новые заявки").build(),
                    ).setAutoCancel(true).apply { if (open != null) setContentIntent(open) }.build()
                try { compat.notify(CHANNEL_ID.hashCode(), summary) } catch (_: SecurityException) { }
            }
        }
    }
}
