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
import ru.urbelyx.app.network.DeviceVault
import ru.urbelyx.app.network.decideLoginRequest
import ru.urbelyx.app.network.loginRequests
import ru.urbelyx.app.network.resetTrustedDevice
import ru.urbelyx.app.network.trustedDevice
import ru.urbelyx.app.model.LoginRequest
import ru.urbelyx.app.network.loginByCode

/** Где сейчас приложение: от входа до рабочих экранов. */
sealed interface Stage {
    data object Loading : Stage
    data class Problem(val message: String) : Stage
    data object SignedOut : Stage
    data class ChangePassword(val required: Boolean) : Stage
    data object PinSetup : Stage
    /** Вход по паролю принят, нужен код из приложения-аутентификатора. */
    data object SecondFactorCode : Stage
    /** Телефон новый: ждёт подтверждения начальника. [text] — готовая строка ядра, [who] — кто может подтвердить. */
    data class DeviceWaiting(val text: String?, val who: String?) : Stage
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
    /** Номер установки и секрет доверенного телефона; null — в тестах без Android. */
    private val deviceVault: DeviceVault? = null,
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

    /** Уведомление «новый телефон сотрудника» — открыть «Сотрудники», где его подтверждают. */
    var peopleToOpen by mutableStateOf(false); private set

    fun openPeople() { peopleToOpen = true }

    fun peopleOpened() { peopleToOpen = false }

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

    /** Логин и пароль ждут кода второго шага — только в памяти, до ввода кода или отмены. */
    private var pending: Pair<String, String>? = null
    private var setupNeeded = false

    fun login(login: String, password: String) = work {
        val s = try {
            io { api.login(login, password) }
        } catch (e: ApiError) {
            if (!e.secondFactorRequired) throw e
            pending = login to password
            stage = Stage.SecondFactorCode
            return@work
        }
        signedIn(s)
    }

    /** Вход работника по коду от мастера (8 цифр или QR). */
    fun loginByCode(code: String) = work {
        val s = try { io { api.loginByCode(code) } } catch (e: ApiError) {
            if (e.invalidCode) { error = "Код не подходит. Он действует 10 минут и один раз — попросите у мастера новый."; return@work }
            throw e
        }
        signedIn(s)
    }

    /** Код из приложения-аутентификатора для входа. Неверный — «Код не подходит», остаёмся на этом экране. */
    fun loginWithCode(code: String) = work {
        val (login, password) = pending ?: return@work signOut()
        val s = try {
            io { api.login(login, password, code) }
        } catch (e: ApiError) {
            if (e.invalidCode || e.secondFactorRequired) { error = "Код не подходит. Введите новый код из приложения."; return@work }
            throw e
        }
        pending = null
        signedIn(s)
    }

    fun cancelCode() { pending = null; signOut() }

    private suspend fun signedIn(s: ru.urbelyx.app.model.Session) {
        vault.write(s.token)
        setupNeeded = s.mustSetUpSecondFactor
        if (s.mustChangePassword) stage = Stage.ChangePassword(required = true) else openSession(s.token)
    }

    fun changePassword(current: String, next: String) = work {
        val token = vault.read() ?: return@work signOut()
        io { api.changePassword(token, current, next) }
        if (session == null) openSession(token) else stage = Stage.Main
    }

    fun cancelPasswordChange() { if (session == null) logout() else stage = Stage.Main }

    fun clearError() { error = null }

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
        checkLoginRequests()
    }

    private suspend fun openSession(token: String) {
        val me = io { api.me(token) }
        // Старое ядро (0.14.0) требовало подключить приложение-аутентификатор.
        if (setupNeeded) { stage = Stage.Problem("Этот способ входа в приложении не поддерживается. Обратитесь к администратору."); return }
        // Новый телефон ждёт подтверждения начальника: до этого ядро к работе не пускает (0.16.0).
        if (!deviceReady(token, me.userId)) return
        val signedIn = SignedIn(api, token, me)
        runCatching { signedIn.loadReference() }
        session = signedIn
        stage = if (pin.isSet) Stage.Main else Stage.PinSetup
        registerDevice(token)
        checkLoginRequests()
    }

    /** Подтверждён ли телефон. Первый ответ approved приносит секрет для кодов входа в панель — сохраняем его. */
    private suspend fun deviceReady(token: String, personId: String): Boolean {
        val device = runCatching { io { api.trustedDevice(token) } }.getOrElse { e -> if (e is ApiError && e.status == 404) return true else throw e }
        device.secret?.let { deviceVault?.saveSecret(personId, it) }
        if (device.state != "pending") return true
        stage = Stage.DeviceWaiting(device.message, device.waitingFor)
        return false
    }

    /** Экран ожидания спрашивает раз в несколько секунд: подтвердили — открываем рабочие экраны. */
    fun checkDevice() = work {
        val token = vault.read() ?: return@work signOut()
        openSession(token)
    }

    /** Есть ли у телефона секрет для кода входа в панель. */
    fun panelSecret(): String? = session?.me?.userId?.let { deviceVault?.secret(it) }

    /** Секрет потерян (очистили данные): попросить начальника подтвердить телефон заново. */
    fun resetDevice() = work {
        val token = vault.read() ?: return@work signOut()
        io { api.resetTrustedDevice(token) }
        deviceVault?.clearSecret()
        session = null
        openSession(token)
    }

    /** Вход в панель ждёт ответа «Это вы?» — показываем поверх рабочих экранов. */
    var loginRequest by mutableStateOf<LoginRequest?>(null); private set

    /** Проверить ждущие входы в панель: по уведомлению и при открытии приложения (вдруг уведомление не дошло). */
    fun checkLoginRequests() {
        val s = session ?: return
        scope.launch { runCatching { io { api.loginRequests(s.token) } }.getOrNull()?.let { loginRequest = it.firstOrNull() } }
    }

    /** «Это я» с нажатым числом или «Нет, это не я». */
    fun answerLoginRequest(approve: Boolean, number: String?) {
        val s = session ?: return
        val request = loginRequest ?: return
        loginRequest = null
        work { io { api.decideLoginRequest(s.token, request.id, approve, number) } }
    }

    fun dismissLoginRequest() { loginRequest = null }

    /** Привязать телефон к уведомлениям этого входа. Ошибка не мешает работе: приложение работает и без них. */
    private fun registerDevice(token: String) {
        val source = deviceToken ?: return
        scope.launch { runCatching { source()?.let { device -> io { api.registerDevice(token, device) } } } }
    }

    private fun signOut() {
        vault.clear(); pin.clear(); session = null; error = null; pending = null; setupNeeded = false
        stage = Stage.SignedOut
    }

    private fun work(block: suspend () -> Unit) {
        busy = true; error = null
        scope.launch {
            try {
                block()
            } catch (e: ApiError) {
                when {
                    e.updateRequired -> stage = Stage.UpdateRequired(e.update)
                    e.deviceApprovalRequired -> { session = null; stage = Stage.DeviceWaiting(null, null) }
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
