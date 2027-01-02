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
 * The address never goes into a notification: with "show all content" Android prints the whole text on the lock screen.
 * With instant push (core:push) this check stays as the fallback: an event already shown by push is marked delivered
 * and does not ring again here; both paths use the same notification id, so one replaces the other.
 */

/**
 * One thing that may deserve a notification. [key] is stable across checks, e.g. "assigned:101".
 * [lockText] is the only line shown on the lock screen: no address, no names.
 * [open] — what a tap opens; null opens the app.
 * [covers] — the key of a plain item about the same event: it stays remembered but does not ring next to this one.
 */
data class WorkItem(val key: String, val title: String, val text: String, val lockText: String = "Новая заявка", val covers: Set<String> = emptySet(), val notificationKey: String = key, val open: NoticeOpen? = null, val emergency: Boolean = false)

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

/** Вызовы по сигналам, о которых телефон уже позвонил, неважно каким путём. Ключ — `signal:<сигнал>:<время вызова>`. */
internal object SignalCalls {
    fun isCall(key: String) = key.startsWith("signal:")

    /** Записать вызов. null — об этом вызове или о более новом по тому же сигналу уже звонили: второй раз не надо. */
    fun claim(rung: Set<String>, key: String): Set<String>? {
        val signal = key.substringBeforeLast(':') + ":"
        val at = key.substringAfterLast(':').toLongOrNull() ?: return rung + key
        val earlier = rung.filterTo(mutableSetOf()) { it.startsWith(signal) }
        if (earlier.any { (it.substringAfterLast(':').toLongOrNull() ?: 0) >= at }) return null
        return rung - earlier + key
    }

    /** Забыть то, чего больше нет в списке ядра. Пришедшее, пока шёл запрос ([asked] его не знает), остаётся: ответ о нём ещё не знал. */
    fun keep(rung: Set<String>, asked: Set<String>, current: Set<String>): Set<String> = rung.filterTo(mutableSetOf()) { it in current || it !in asked }
}

internal object WorkItems {
    /**
     * Показывается не больше пяти уведомлений, остальные — строкой «Ещё N». Поэтому сначала срочные и с ближайшим
     * сроком (просроченные — первыми), иначе при пачке заявок просроченная могла уйти в «Ещё N».
     */
    fun worker(applications: List<ru.urbelyx.staff.network.WorkerApplication>) = applications.sortedWith(urgentFirst).map {
        WorkItem("assigned:${it.id}", "Новая заявка ${it.publicNumber}", it.topic, open = task(it.id))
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
        .map { WorkItem("returned:${it.id}", "Отчёт вернули ${it.publicNumber}", it.topic, "Отчёт вернули на доработку", open = task(it.id)) }

    /**
     * Сигналы, которые никто не принял. На случай, если уведомление через push не дошло. Адреса на заблокированном экране нет.
     */
    fun signals(signals: List<ru.urbelyx.staff.network.StaffSignal>, personId: String) = signals
        .sortedBy { if (it.kind == "emergency") 0 else 1 }
        .mapNotNull { signal ->
            val key = signal.alertKey(personId) ?: return@mapNotNull null
            val head = SIGNAL_TITLES[signal.kind] ?: "Требует внимания"
            WorkItem(key, head + signal.taskNumber?.let { " №$it" }.orEmpty(), signal.serviceName.ifBlank { "Откройте, чтобы принять" }, head,
                covers = signal.taskNumber?.let { setOf("unassigned:$it", "review:$it") }.orEmpty(), notificationKey = "signal:${signal.id}", open = openSignal(signal), emergency = signal.kind == "emergency")
        }

    private fun task(number: Long) = NoticeOpen("application", number)

    /** То же, что открывает мгновенное уведомление о сигнале (server: modules/signals/service/deliver.ts, StaffPushMessage). */
    internal fun openSignal(signal: ru.urbelyx.staff.network.StaffSignal): NoticeOpen = when {
        signal.kind == "report_confirm" || signal.kind == "report_review" -> NoticeOpen("report", signal.taskNumber, signal.subjectId, signal.kind, signal.id)
        signal.kind.startsWith("transfer_") || signal.taskNumber == null -> NoticeOpen("home", signal.taskNumber, type = signal.kind, signalId = signal.id)
        else -> NoticeOpen("application", signal.taskNumber, type = signal.kind, signalId = signal.id)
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
        WorkItem("offer:${it.number}", "Вам предложена заявка №${it.number}", it.topic, "Предложена заявка", open = NoticeOpen("offers", it.number))
    }

    private val RETURNED = setOf("returned", "needs_clarification")

    fun unassigned(applications: List<ru.urbelyx.staff.network.ForemanApplication>) = applications
        // Пока ядро само предлагает заявку исполнителям или ждёт смены, начальника не зовём.
        .filter { it.assigneeUserId == null && it.dispatch.isEmpty() && it.status !in setOf("closed", "completed", "awaiting_review") }
        .map { WorkItem("unassigned:${it.id}", "Заявка без исполнителя ${it.publicNumber}", it.topic, open = task(it.id)) }

    fun reports(applications: List<ru.urbelyx.staff.network.ForemanApplication>) = applications
        .filter { it.status == "awaiting_review" }
        .map { WorkItem("review:${it.id}", "Отчёт на проверку ${it.publicNumber}", it.topic, open = task(it.id)) }
}

class NewWorkCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val vault = SessionVault(applicationContext)
        val token = vault.read() ?: run { cancel(applicationContext); return Result.success() }
        val baseUrl = vault.readBaseUrl().ifBlank { return Result.success() }
        val version = inputData.getString(KEY_VERSION) ?: VERSION_UNKNOWN
        val deliveredStore = DeliveredStore(applicationContext)
        var asked = emptySet<String>()
        var found: Pair<String, List<WorkItem>>? = null
        for (pause in PAUSES_MS) {
            kotlinx.coroutines.delay(pause)
            try {
                asked = deliveredStore.read()
                found = if (vault.readAccountType() == "staff") staffItems(baseUrl, token, version) else workerItems(baseUrl, token, version)
                break
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                // Отказ ядра повтором не исправить. А сеть свёрнутому приложению Android открывает не сразу: первый запрос
                // часто падает, хотя связь есть. Раньше это записывалось как «проверено», и проверок в фоне не было вовсе.
                if (!worthRetry(failure)) return Result.success()
            }
        }
        val (profile, items) = found ?: return if (runAttemptCount < MAX_TRIES) Result.retry() else Result.success()
        // Пока спрашивали ядро, человек вышел: показывать уже некому.
        if (vault.read() != token) return Result.success()
        val store = SeenStore(applicationContext)
        val before = store.read(profile)
        val result = NewWorkDetector.detect(before, items)
        store.write(profile, result.seen)
        val delivered = deliveredStore.read()
        val toNotify = result.toNotify.filter { it.key !in delivered }
        // A key that left the list (report resent, application closed) is forgotten, so a second return rings again.
        deliveredStore.retain(asked, result.seen)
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
        return "worker:${me.login}" to WorkItems.signals(signals(baseUrl, token, version), me.login) +
            WorkItems.offers(api.offers(token)) + WorkItems.worker(applications)
    }

    private fun staffItems(baseUrl: String, token: String, version: String): Pair<String, List<WorkItem>> {
        val api = StaffMobileApi(baseUrl, appVersionName = version)
        val me = api.me(token)
        val canAssign = "application.update" in me.capabilities && "queue.read" in me.capabilities
        val canReview = "application.completion_review" in me.capabilities
        // Сигналы первыми: показываем не больше пяти, и память «уже видел» тоже не бесконечна.
        val items = WorkItems.signals(signals(baseUrl, token, version), me.login).toMutableList()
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

    /** Сигналы человека; уведомления о тех, что уже приняли или сняли, сразу уходят из шторки. */
    private fun signals(baseUrl: String, token: String, version: String): List<ru.urbelyx.staff.network.StaffSignal> {
        val askedAt = System.currentTimeMillis()
        return ru.urbelyx.staff.network.SignalsApi(baseUrl, version).mine(token).also { all ->
            WorkNotices.keepWaitingSignals(applicationContext, all.filter { it.state == "open" }.mapTo(mutableSetOf()) { it.id }, all.size, askedAt)
        }
    }

    private class SeenStore(context: Context) {
        private val prefs = context.getSharedPreferences("urbelyx-staff-new-work", Context.MODE_PRIVATE)
        // The profile is hashed so the login itself is not written next to the list.
        private fun key(profile: String) = "seen:" + MessageDigest.getInstance("SHA-256").digest(profile.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
        fun read(profile: String): Set<String>? = prefs.getStringSet(key(profile), null)?.toSet()
        fun write(profile: String, seen: Set<String>) { prefs.edit().putStringSet(key(profile), seen.take(MAX_SEEN).toSet()).apply() }
    }

    /**
     * Keys already shown by push ("assigned:101"); application ids are unique on the server, so no profile is needed.
     * Calls of signals are written by both paths. Push arrives while the check is running, so every change is under one lock.
     */
    private class DeliveredStore(context: Context) {
        private val prefs = context.getSharedPreferences("urbelyx-staff-new-work", Context.MODE_PRIVATE)
        fun read(): Set<String> = prefs.getStringSet(KEY_DELIVERED, null)?.toSet().orEmpty()
        private fun write(keys: Set<String>) { prefs.edit().putStringSet(KEY_DELIVERED, keys).apply() }
        fun add(key: String) = synchronized(DELIVERED_LOCK) { write((read().toList().takeLast(MAX_SEEN - 1) + key).toSet()) }
        fun claimCall(key: String): Boolean = synchronized(DELIVERED_LOCK) { SignalCalls.claim(read(), key)?.let { write(it); true } ?: false }
        fun retain(asked: Set<String>, current: Set<String>) = synchronized(DELIVERED_LOCK) { write(SignalCalls.keep(read(), asked, current)) }
    }

    companion object {
        private const val KEY_DELIVERED = "push-delivered"
        private val DELIVERED_LOCK = Any()
        private const val UNIQUE_PERIODIC = "staff-new-work-periodic"
        private const val UNIQUE_NOW = "staff-new-work-now"
        private const val KEY_VERSION = "app_version"
        private const val VERSION_UNKNOWN = "0.0.0"
        private const val CHANNEL_ID = "new-work"
        private const val MAX_DEPARTMENTS = 10
        private const val MAX_SEEN = 500
        private const val MAX_SHOWN = 5
        /** Паузы перед попытками внутри одной проверки: пока она идёт, Android держит сеть открытой. */
        private val PAUSES_MS = longArrayOf(0, 2_000, 5_000, 10_000)
        /** Дальше ждём следующей проверки через 15 минут. */
        private const val MAX_TRIES = 3

        internal fun worthRetry(failure: Exception): Boolean = failure is java.io.IOException ||
            failure is ru.urbelyx.staff.network.WorkerApiException && (failure.status >= 500 || failure.status == 429)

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

        /** Сейчас позвоним об этом вызове. false — о нём уже позвонили другим путём: второй раз не надо. */
        fun claimCall(context: Context, key: String): Boolean = DeliveredStore(context.applicationContext).claimCall(key)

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
            fun tap(id: Int, open: NoticeOpen?): PendingIntent? = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
                launch.addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                PendingIntent.getActivity(context, id, open?.put(launch) ?: launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
            val icon = BrandR.drawable.ic_stat_brand
            val colour = context.getColor(BrandR.color.staff_brand_notification)
            val compat = NotificationManagerCompat.from(context)
            // Из пачки Android озвучивает только первое уведомление, остальные глушит: первой отправляем аварию.
            // Место в шторке задаёт время: чем срочнее, тем позже, поэтому самые срочные остаются сверху.
            val now = System.currentTimeMillis()
            items.take(MAX_SHOWN).sortedBy { !it.emergency }.forEachIndexed { place, item ->
                // Мгновенное уведомление о том же вызове могло прийти, пока мы спрашивали ядро. Не показанное здесь («Ещё N») звонит через push.
                if (SignalCalls.isCall(item.key) && !claimCall(context, item.key)) return@forEachIndexed
                val id = item.notificationKey.hashCode()
                // Авария идёт в свой канал, тот же, что у мгновенного уведомления. Его создаёт запуск приложения (StaffPushChannel).
                val channel = if (item.emergency && manager.getNotificationChannel(WorkNotices.EMERGENCY_CHANNEL) != null) WorkNotices.EMERGENCY_CHANNEL else CHANNEL_ID
                // The lock screen shows only a neutral line until unlocked.
                val public = NotificationCompat.Builder(context, channel).setSmallIcon(icon).setColor(colour).setContentTitle(Brand.NAME).setContentText(item.lockText).build()
                val notification = NotificationCompat.Builder(context, channel)
                    .setSmallIcon(icon)
                    .setColor(colour)
                    .setContentTitle(item.title)
                    .setContentText(item.text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(item.text))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .setPublicVersion(public)
                    .setWhen(now - place * 1000L)
                    .setAutoCancel(true)
                    .also { WorkNotices.markSignal(it, item.open?.signalId.orEmpty(), item.emergency) }
                    .apply { tap(id, item.open)?.let(::setContentIntent) }
                    .build()
                try { compat.notify(id, notification) } catch (_: SecurityException) { }
            }
            if (items.size > MAX_SHOWN) {
                val summary = NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(icon).setColor(colour)
                    .setContentTitle("Ещё ${items.size - MAX_SHOWN} новых").setContentText("Откройте приложение, чтобы увидеть все")
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(
                        NotificationCompat.Builder(context, CHANNEL_ID).setSmallIcon(icon).setColor(colour).setContentTitle(Brand.NAME).setContentText("Новые заявки").build(),
                    ).setAutoCancel(true).apply { tap(CHANNEL_ID.hashCode(), null)?.let(::setContentIntent) }.build()
                try { compat.notify(CHANNEL_ID.hashCode(), summary) } catch (_: SecurityException) { }
            }
        }
    }
}
