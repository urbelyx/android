package ru.urbelyx.app.tasks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.urbelyx.app.model.AppVersion
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.network.PinLock
import ru.urbelyx.app.network.PinResult
import ru.urbelyx.app.network.PlatformApi
import ru.urbelyx.app.network.SessionVault

/** Где сейчас приложение: от входа до рабочих экранов. */
sealed interface Stage {
    data object Loading : Stage
    data class Problem(val message: String) : Stage
    data object SignedOut : Stage
    data class ChangePassword(val required: Boolean) : Stage
    data object PinSetup : Stage
    data class Locked(val wrongLeft: Int? = null) : Stage
    data object Main : Stage
    /** Ядро больше не обслуживает эту сборку (426) — только скачать новую. */
    data class UpdateRequired(val update: AppVersion?) : Stage
}

/**
 * Порядок входа: логин и пароль → (смена временного пароля) → ПИН → рабочие экраны.
 * При возвращении в приложение после 60 секунд в фоне — снова ПИН. Ключ входа хранит [SessionVault].
 */
class AppController(
    private val api: PlatformApi,
    private val vault: SessionVault,
    private val pin: PinLock,
    private val scope: CoroutineScope,
    /** Номер этой сборки (versionCode) — для проверки обязательного обновления. */
    private val appBuild: Int = 0,
    /** Ключ устройства для уведомлений (FCM); null — уведомлений в этой сборке нет. */
    private val deviceToken: (suspend () -> String?)? = null,
) {
    var stage by mutableStateOf<Stage>(Stage.Loading); private set
    var session by mutableStateOf<SignedIn?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var backgroundAt: Long? = null

    /** Задача из нажатого уведомления: откроется, как только будут рабочие экраны (после ПИН). */
    var taskToOpen by mutableStateOf<String?>(null); private set

    fun openTask(id: String) { taskToOpen = id }

    fun taskOpened() { taskToOpen = null }

    val pinIsSet: Boolean get() = pin.isSet

    fun start() {
        stage = when {
            vault.read() == null -> Stage.SignedOut
            !pin.isSet -> { vault.clear(); Stage.SignedOut }
            else -> Stage.Locked()
        }
        // Проверка версии до входа: без сети или без объявленной версии просто продолжаем.
        scope.launch {
            val version = runCatching { io { api.appVersion() } }.getOrNull() ?: return@launch
            if (version.minBuild > 0 && appBuild in 1 until version.minBuild) stage = Stage.UpdateRequired(version)
        }
    }

    fun login(login: String, password: String) = work {
        val s = io { api.login(login, password) }
        vault.write(s.token)
        if (s.mustChangePassword) stage = Stage.ChangePassword(required = true) else openSession(s.token)
    }

    fun changePassword(current: String, next: String) = work {
        val token = vault.read() ?: return@work signOut()
        io { api.changePassword(token, current, next) }
        if (session == null) openSession(token) else stage = Stage.Main
    }

    fun cancelPasswordChange() { if (session == null) logout() else stage = Stage.Main }

    fun askPasswordChange() { error = null; stage = Stage.ChangePassword(required = false) }

    fun setPin(value: String) { pin.set(value); stage = if (session != null) Stage.Main else Stage.Locked() }

    fun askPinChange() { stage = Stage.PinSetup }

    fun cancelPinChange() { if (session != null && pin.isSet) stage = Stage.Main }

    fun unlock(value: String) {
        when (val result = pin.check(value)) {
            PinResult.Ok -> if (session != null) stage = Stage.Main else work { openSession(vault.read() ?: return@work signOut()) }
            is PinResult.Wrong -> stage = Stage.Locked(result.attemptsLeft)
            PinResult.Reset -> signOut()
        }
    }

    fun retry() { val token = vault.read(); if (token == null) signOut() else work { openSession(token) } }

    fun logout() {
        val current = session
        // Сначала отвязать телефон от уведомлений, потом закрыть вход (ядро и само не шлёт на закрытый вход).
        scope.launch { current?.let { io { runCatching { api.unregisterDevice(it.token) } }; it.logout() } }
        signOut()
    }

    /** Ядро сказало «вход больше не действует» (401). */
    fun signedOut() = signOut()

    fun onBackground() { backgroundAt = System.currentTimeMillis() }

    fun onForeground() {
        val since = backgroundAt ?: return
        backgroundAt = null
        if (stage == Stage.Main && pin.isSet && System.currentTimeMillis() - since > LOCK_AFTER_MS) stage = Stage.Locked()
    }

    private suspend fun openSession(token: String) {
        val me = io { api.me(token) }
        val signedIn = SignedIn(api, token, me)
        runCatching { signedIn.loadReference() }
        session = signedIn
        stage = if (pin.isSet) Stage.Main else Stage.PinSetup
        registerDevice(token)
    }

    /** Привязать телефон к уведомлениям этого входа. Ошибка не мешает работе: приложение работает и без них. */
    private fun registerDevice(token: String) {
        val source = deviceToken ?: return
        scope.launch { runCatching { source()?.let { device -> io { api.registerDevice(token, device) } } } }
    }

    private fun signOut() {
        vault.clear(); pin.clear(); session = null; error = null; stage = Stage.SignedOut
    }

    private fun work(block: suspend () -> Unit) {
        busy = true; error = null
        scope.launch {
            try {
                block()
            } catch (e: ApiError) {
                when {
                    e.updateRequired -> stage = Stage.UpdateRequired(e.update)
                    e.signedOut && stage != Stage.SignedOut -> signOut()
                    stage == Stage.Loading || stage is Stage.Locked -> stage = Stage.Problem(e.message)
                    else -> error = e.message
                }
            } finally {
                busy = false
            }
        }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object { const val LOCK_AFTER_MS = 60_000L }
}
