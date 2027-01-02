package ru.urbelyx.staff.push

import android.app.Application
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import ru.rustore.sdk.pushclient.RuStorePushClient
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.StaffMobileApi
import ru.urbelyx.staff.network.WorkerApi
import ru.urbelyx.staff.network.WorkerApiException
import ru.urbelyx.staff.offline.NewWorkCheckWorker
import kotlin.coroutines.resume

/** Ключи проекта из сборки (BuildConfig приложения). Пустое значение — этот поставщик в сборке выключен. */
data class StaffPushConfig(
    val firebaseAppId: String = "",
    val firebaseApiKey: String = "",
    val firebaseProjectId: String = "",
    val firebaseSenderId: String = "",
    val ruStoreProjectId: String = "",
) {
    val firebaseConfigured: Boolean get() = listOf(firebaseAppId, firebaseApiKey, firebaseProjectId, firebaseSenderId).all(String::isNotBlank)
    val ruStoreConfigured: Boolean get() = ruStoreProjectId.isNotBlank()
}

/** Состояние мгновенных уведомлений для экрана «Готовность приложения». */
enum class StaffPushStatus { NOT_IN_BUILD, NOT_REGISTERED, ACTIVE, SERVER_OFF, UNAVAILABLE }

/** Событие для открытого приложения. */
sealed interface StaffPushEvent {
    /** Вход завершили из панели — сразу выйти. */
    data object SessionRevoked : StaffPushEvent
    /** Предложили заявку или сняли предложение — обновить список на экране. */
    data object OffersChanged : StaffPushEvent
}

/**
 * Мгновенные уведомления: получение токена (FCM, если есть Google-сервисы, иначе RuStore), отправка его в Core после
 * входа и удаление при выходе. Опрос раз в 15 минут (NewWorkCheckWorker) остаётся запасным путём.
 */
object StaffPush {
    private const val PREFS = "urbelyx-staff-push"
    private const val TOKEN_TIMEOUT_MS = 15_000L
    @Volatile private var config = StaffPushConfig()
    @Volatile private var firebaseReady = false
    @Volatile private var ruStoreReady = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableEvents = MutableSharedFlow<StaffPushEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<StaffPushEvent> = mutableEvents

    /** Вызывать один раз из Application.onCreate (главный процесс). Без ключей в сборке ничего не запускает. */
    fun initialize(application: Application, buildConfig: StaffPushConfig, appVersionName: String) {
        config = buildConfig
        StaffPushChannel.ensureAll(application)
        if (buildConfig.firebaseConfigured) firebaseReady = runCatching {
            if (FirebaseApp.getApps(application).isEmpty()) {
                FirebaseApp.initializeApp(application, FirebaseOptions.Builder()
                    .setApplicationId(buildConfig.firebaseAppId).setApiKey(buildConfig.firebaseApiKey)
                    .setProjectId(buildConfig.firebaseProjectId).setGcmSenderId(buildConfig.firebaseSenderId).build())
            }
            FirebaseMessaging.getInstance().isAutoInitEnabled = true
            true
        }.getOrDefault(false)
        if (buildConfig.ruStoreConfigured) ruStoreReady = runCatching {
            RuStorePushClient.init(application = application, projectId = buildConfig.ruStoreProjectId)
            true
        }.getOrDefault(false)
        prefs(application).edit().putString("app_version", appVersionName).apply()
    }

    fun status(context: Context): StaffPushStatus {
        if (!config.firebaseConfigured && !config.ruStoreConfigured) return StaffPushStatus.NOT_IN_BUILD
        return runCatching { StaffPushStatus.valueOf(prefs(context).getString("status", null) ?: "") }.getOrDefault(StaffPushStatus.NOT_REGISTERED)
    }

    /**
     * После входа: получить токен устройства и привязать к текущей сессии в Core. Ошибки не мешают работе, но и не забываются:
     * не вышло из-за связи, сбоя ядра или Google — [PushRegisterWorker] повторит сам, без перезапуска приложения.
     */
    suspend fun register(context: Context, baseUrl: String, sessionToken: String, accountType: String, appVersionName: String) {
        if (tryRegister(context, baseUrl, sessionToken, accountType, appVersionName) == PushAttempt.AGAIN) PushRegisterWorker.schedule(context)
        else PushRegisterWorker.cancel(context)
    }

    /** Телефон привязан, или повтором не помочь. Нет — при возвращении в приложение стоит попробовать сразу. */
    fun needsRegister(context: Context): Boolean = (firebaseReady || ruStoreReady) && status(context) in setOf(StaffPushStatus.NOT_REGISTERED, StaffPushStatus.UNAVAILABLE)

    internal suspend fun tryRegister(context: Context, baseUrl: String, sessionToken: String, accountType: String, appVersionName: String): PushAttempt {
        val app = context.applicationContext
        if (!firebaseReady && !ruStoreReady) { setStatus(app, if (config.firebaseConfigured || config.ruStoreConfigured) StaffPushStatus.UNAVAILABLE else StaffPushStatus.NOT_IN_BUILD); return PushAttempt.DONE }
        val device = deviceToken() ?: run { setStatus(app, StaffPushStatus.UNAVAILABLE); return PushAttempt.AGAIN }
        val delivery = try {
            if (accountType == "staff") StaffMobileApi(baseUrl, appVersionName = appVersionName).registerPushDevice(sessionToken, device.first, device.second)
            else WorkerApi(baseUrl, appVersionName = appVersionName).registerPushDevice(sessionToken, device.first, device.second)
        } catch (failure: WorkerApiException) {
            // 404 — старый Core без модуля push: работаем на опросе, как раньше.
            setStatus(app, if (failure.status == 404) StaffPushStatus.SERVER_OFF else StaffPushStatus.NOT_REGISTERED)
            return if (failure.status >= 500 || failure.status == 429) PushAttempt.AGAIN else PushAttempt.DONE
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            setStatus(app, StaffPushStatus.NOT_REGISTERED); return PushAttempt.AGAIN
        }
        prefs(app).edit().putString("provider", device.first).apply()
        setStatus(app, if (delivery) StaffPushStatus.ACTIVE else StaffPushStatus.SERVER_OFF)
        return PushAttempt.DONE
    }

    internal fun appVersion(context: Context): String = prefs(context).getString("app_version", null) ?: "0.0.0"

    /** Перед выходом: убрать токены этой сессии в Core. Сетевой сбой не мешает выходу (сервер сам не шлёт на завершённую сессию). */
    fun unregister(context: Context, baseUrl: String, sessionToken: String, accountType: String, appVersionName: String) {
        PushRegisterWorker.cancel(context)
        runCatching {
            if (accountType == "staff") StaffMobileApi(baseUrl, appVersionName = appVersionName).unregisterPushDevice(sessionToken)
            else WorkerApi(baseUrl, appVersionName = appVersionName).unregisterPushDevice(sessionToken)
        }
        setStatus(context.applicationContext, StaffPushStatus.NOT_REGISTERED)
    }

    /** Общий обработчик входящего push для FCM и RuStore. */
    fun handle(context: Context, data: Map<String, String>) {
        val message = StaffPushMessage.parse(data) ?: return
        val app = context.applicationContext
        val vault = SessionVault(app)
        if (message.isSessionRevoked) {
            // Только если на телефоне есть вход того же контура: чужое или повторное сообщение ничего не ломает.
            if (vault.read() != null && (message.sessionKind.isEmpty() || message.sessionKind == vault.readAccountType())) {
                vault.clear()
                NewWorkCheckWorker.cancel(app)
                PushRegisterWorker.cancel(app)
                ru.urbelyx.staff.offline.WorkNotices.clear(app)
                setStatus(app, StaffPushStatus.NOT_REGISTERED)
                mutableEvents.tryEmit(StaffPushEvent.SessionRevoked)
            }
            return
        }
        if (vault.read() == null) return // вышли из приложения — уведомления о работе не показываем
        if (message.isOfferClosed) {
            message.applicationId?.let { NewWorkCheckWorker.dismissOffer(app, it) }
            mutableEvents.tryEmit(StaffPushEvent.OffersChanged)
            return
        }
        if (message.type == StaffPushMessage.TYPE_OFFER) mutableEvents.tryEmit(StaffPushEvent.OffersChanged)
        // Об этом вызове уже позвонила фоновая проверка (связь с ядром вернулась раньше, чем с Google), или пришёл старый вызов после нового.
        if (message.signalKey?.let { NewWorkCheckWorker.claimCall(app, it) } == false) return
        message.pollingKey?.let { NewWorkCheckWorker.markDelivered(app, it) }
        StaffPushNotifier.show(app, message)
    }

    /** Новый токен от поставщика: перепривязать, если вход есть. */
    fun onNewToken(context: Context) {
        val app = context.applicationContext
        val vault = SessionVault(app)
        val token = vault.read() ?: return
        val baseUrl = vault.readBaseUrl().ifBlank { return }
        val version = appVersion(app)
        scope.launch { register(app, baseUrl, token, vault.readAccountType(), version) }
    }

    private suspend fun deviceToken(): Pair<String, String>? {
        if (firebaseReady) fcmToken()?.let { return "fcm" to it }
        if (ruStoreReady) ruStoreToken()?.let { return "rustore" to it }
        return null
    }

    private suspend fun fcmToken(): String? = withTimeoutOrNull(TOKEN_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            runCatching { FirebaseMessaging.getInstance().token }
                .onFailure { continuation.resume(null) }
                .onSuccess { task -> task.addOnCompleteListener { done -> if (continuation.isActive) continuation.resume(if (done.isSuccessful) done.result?.takeIf(String::isNotBlank) else null) } }
        }
    }

    private suspend fun ruStoreToken(): String? = withTimeoutOrNull(TOKEN_TIMEOUT_MS) {
        suspendCancellableCoroutine { continuation ->
            runCatching {
                RuStorePushClient.getToken()
                    .addOnSuccessListener { token -> if (continuation.isActive) continuation.resume(token.takeIf(String::isNotBlank)) }
                    .addOnFailureListener { if (continuation.isActive) continuation.resume(null) }
            }.onFailure { if (continuation.isActive) continuation.resume(null) }
        }
    }

    private fun setStatus(context: Context, status: StaffPushStatus) { prefs(context).edit().putString("status", status.name).apply() }
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
