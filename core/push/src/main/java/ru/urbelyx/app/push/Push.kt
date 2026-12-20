package ru.urbelyx.app.push

import android.app.Application
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import ru.urbelyx.app.network.PlatformApi
import ru.urbelyx.app.network.SessionVault
import kotlin.coroutines.resume

/** Ключи проекта Firebase из сборки. Пусто — уведомлений в этой сборке нет, приложение работает как раньше. */
data class PushConfig(val appId: String = "", val apiKey: String = "", val projectId: String = "", val senderId: String = "") {
    val configured: Boolean get() = listOf(appId, apiKey, projectId, senderId).all(String::isNotBlank)
}

/**
 * Уведомления на телефон: ключ устройства FCM, его привязка ко входу в ядре (PUT /me/device) и показ.
 * Ядро шлёт только сотрудникам и только о состоявшемся действии; выход или конец входа — и уведомления прекращаются.
 */
object Push {
    private const val TOKEN_TIMEOUT_MS = 15_000L
    @Volatile private var ready = false
    @Volatile private var api: PlatformApi? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Пришёл запрос «Вход в панель. Это вы?» — открытое приложение сразу показывает его. */
    val loginRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** Один раз из Application.onCreate. Без ключей в сборке ничего не запускает. */
    fun initialize(application: Application, config: PushConfig, api: PlatformApi) {
        this.api = api
        PushChannel.ensureAll(application)
        if (!config.configured) return
        ready = runCatching {
            if (FirebaseApp.getApps(application).isEmpty()) {
                FirebaseApp.initializeApp(application, FirebaseOptions.Builder()
                    .setApplicationId(config.appId).setApiKey(config.apiKey)
                    .setProjectId(config.projectId).setGcmSenderId(config.senderId).build())
            }
            FirebaseMessaging.getInstance().isAutoInitEnabled = true
            true
        }.getOrDefault(false)
    }

    /** Ключ устройства или null (нет ключей в сборке, нет сервисов Google, нет сети). */
    suspend fun deviceToken(): String? {
        if (!ready) return null
        return withTimeoutOrNull(TOKEN_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                runCatching { FirebaseMessaging.getInstance().token }
                    .onFailure { if (cont.isActive) cont.resume(null) }
                    .onSuccess { task ->
                        task.addOnCompleteListener { done ->
                            if (cont.isActive) cont.resume(if (done.isSuccessful) done.result?.takeIf(String::isNotBlank) else null)
                        }
                    }
            }
        }
    }

    /** Входящее уведомление. Вышли из приложения — о работе не показываем. */
    fun handle(context: Context, data: Map<String, String>) {
        val message = PushMessage.parse(data) ?: return
        if (SessionVault(context.applicationContext).read() == null) return
        PushNotifier.show(context.applicationContext, message)
        if (message.type == "login_request") loginRequests.tryEmit(Unit)
    }

    /** Firebase выдал новый ключ устройства — перепривязать к текущему входу. */
    fun onNewToken(context: Context, token: String) {
        val session = SessionVault(context.applicationContext).read() ?: return
        val platform = api ?: return
        scope.launch { runCatching { platform.registerDevice(session, token) } }
    }
}
