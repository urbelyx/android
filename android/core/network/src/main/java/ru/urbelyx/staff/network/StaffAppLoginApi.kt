package ru.urbelyx.staff.network

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Мессенджер для входа: telegram | max. */
data class MessengerChannel(val channel: String, val label: String)

/** Запрос входа через мессенджер: ключ для опроса, число с экрана, срок и ссылка на бота. */
data class MessengerLoginStart(val requestToken: String, val matchCode: Int, val expiresAt: String, val link: String)

data class StaffAppLoginResult(
    val accountType: String,
    val workerSession: WorkerSession? = null,
    val staffSession: StaffMobileSession? = null,
)

/**
 * Вход в ядро новой платформы: пароль (с кодом второго шага, если ядро его просит), код от мастера, MAX.
 * После входа «кто я» решает, исполнитель это или сотрудник с очередью, — как раньше решал `accountType`.
 */
class StaffAppLoginApi(
    private val baseUrl: String,
    private val appVersionName: String = "0.0.0",
    private val onAppUpdate: ((StaffAppUpdate) -> Unit)? = null,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val http = CoreHttp(baseUrl, appVersionName, onAppUpdate, openConnection)

    fun login(login: String, password: String): StaffAppLoginResult = signIn(login, password, null)

    /** Вход исполнителя по одноразовому коду от мастера (8 цифр или содержимое QR). Неверный формат на сервер не отправляется. */
    fun loginWithCode(code: String): StaffAppLoginResult {
        val digits = WorkerLoginCode.parse(code) ?: throw StaffAppLoginException(400, "invalid_code_format", "Введите 8 цифр кода от мастера.")
        return session { http.json("POST", "/auth/code", null, withDevice(JSONObject().put("code", digits).put("client", "android"))) }
    }

    /** Второй шаг: ядро не выдаёт отдельный ключ проверки, поэтому вход повторяется с кодом (логин и пароль — только в памяти). */
    fun completeTotp(challengeToken: String, totp: String): StaffAppLoginResult {
        val (login, password) = challenges[challengeToken]
            ?: throw StaffAppLoginException(410, "totp_challenge_expired", "Время для кода вышло. Войдите заново.")
        return signIn(login, password, totp).also { challenges.remove(challengeToken) }
    }

    /** Мессенджеры, через которые сервер разрешает вход (пустой список — вход через мессенджер выключен). */
    fun messengerChannels(): List<MessengerChannel> {
        val (status, json) = http.raw("GET", "/auth/messenger/channels", null, null)
        if (status !in 200..299) return emptyList()
        return json?.optJSONArray("items").objects().map { MessengerChannel(it.optString("channel"), it.optString("title")) }
            .filter { it.channel == "max" }
    }

    /** Новый запрос входа через мессенджер: ссылка на бота и число, которое человек выберет в боте. */
    fun startMessengerLogin(channel: String): MessengerLoginStart {
        val (status, json) = http.raw("POST", "/auth/messenger/start", null, withDevice(JSONObject().put("channel", channel)))
        if (status !in 200..299 || json == null) throw failure(status, json)
        return MessengerLoginStart(json.getString("requestToken"), json.optInt("matchCode"), json.optString("expiresAt"), json.getString("link"))
    }

    /** null — человек ещё не ответил в боте; результат — вход выполнен; исключение 410 — отклонён или устарел. */
    fun pollMessengerLogin(requestToken: String): StaffAppLoginResult? {
        val (status, json) = http.raw("POST", "/auth/messenger/poll", null, JSONObject().put("requestToken", requestToken))
        if (status == 202) return null
        if (status == 401) throw StaffAppLoginException(410, "expired", "Запрос входа устарел. Начните заново.")
        if (status !in 200..299 || json == null) throw failure(status, json)
        return session { json }
    }

    private fun signIn(login: String, password: String, code: String?): StaffAppLoginResult {
        val body = withDevice(JSONObject().put("login", login).put("password", password).put("client", "android"))
        code?.let { body.put("code", it) }
        return try {
            session { http.json("POST", "/auth/login", null, body) }
        } catch (error: StaffAppLoginException) {
            if (error.code != "totp_required" && error.code != "invalid_totp") throw error
            val challenge = java.util.UUID.randomUUID().toString()
            challenges[challenge] = login to password
            throw StaffAppLoginException(error.status, error.code, error.message, challenge)
        }
    }

    /** Ключ входа → «кто я» → исполнитель или сотрудник с правами. */
    private fun session(open: () -> JSONObject): StaffAppLoginResult {
        val json = try { open() } catch (error: WorkerApiException) { throw translate(error) }
        val token = json.getString("token")
        if (json.optBoolean("mustChangePassword")) {
            throw StaffAppLoginException(403, "password_change_required", "Пароль временный. Смените его при входе в панель, затем войдите здесь.")
        }
        val me = try { CoreSessions.me(http, token) } catch (error: WorkerApiException) { throw translate(error) }
        val userId = me.getString("userId")
        val name = me.optString("name")
        if (CoreSessions.isWorker(me)) return StaffAppLoginResult("worker", workerSession = WorkerSession(token, userId, name))
        return StaffAppLoginResult("staff", staffSession = StaffMobileApi(baseUrl, appVersionName, onAppUpdate, openConnection).me(token))
    }

    private fun withDevice(body: JSONObject): JSONObject =
        body.apply { CoreClient.device?.let { (id, name) -> put("deviceId", id).put("deviceName", name) } }

    private fun failure(status: Int, json: JSONObject?): StaffAppLoginException = translate(
        WorkerApiException(status, json?.optString("message").orEmpty().ifBlank { "Ошибка сервера ($status)" }, json?.optString("code").orEmpty()),
    )

    /** Коды ядра → коды, на которые уже рассчитан экран входа. */
    private fun translate(error: WorkerApiException): StaffAppLoginException = StaffAppLoginException(
        status = error.status,
        code = when (error.code) {
            "second_factor_required" -> "totp_required"
            "invalid_code" -> "invalid_totp"
            else -> error.code
        },
        message = error.message,
    )

    private companion object {
        val challenges = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()
    }
}

class StaffAppLoginException(
    val status: Int,
    val code: String,
    override val message: String,
    val challengeToken: String? = null,
) : Exception(message)
