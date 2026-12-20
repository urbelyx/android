package ru.urbelyx.staff.network

import org.json.JSONObject
import java.io.ByteArrayOutputStream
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

class StaffAppLoginApi(
    private val baseUrl: String,
    private val appVersionName: String = "0.0.0",
    private val onAppUpdate: ((StaffAppUpdate) -> Unit)? = null,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val root = baseUrl.trim().trimEnd('/').also {
        require(it.startsWith("https://", ignoreCase = true)) { "Адрес API должен начинаться с https://" }
    }

    fun login(login: String, password: String): StaffAppLoginResult = post("/auth/login", JSONObject()
        .put("login", login)
        .put("password", password)
        .put("deviceLabel", "Urbelyx Staff Android"))

    /** Вход исполнителя по одноразовому коду от мастера (8 цифр или содержимое QR). Неверный формат на сервер не отправляется. */
    fun loginWithCode(code: String): StaffAppLoginResult {
        val digits = WorkerLoginCode.parse(code) ?: throw StaffAppLoginException(400, "invalid_code_format", "Введите 8 цифр кода от мастера.")
        return post("/auth/code", JSONObject()
            .put("code", digits)
            .put("deviceLabel", "Urbelyx Staff Android"))
    }

    fun completeTotp(challengeToken: String, totp: String): StaffAppLoginResult = post("/auth/totp", JSONObject()
        .put("challengeToken", challengeToken)
        .put("totp", totp))

    /** Мессенджеры, через которые сервер разрешает вход (пустой список — вход через мессенджер выключен). */
    fun messengerChannels(): List<MessengerChannel> {
        val (status, json) = exchange("GET", "/auth/messenger/channels", null)
        if (status !in 200..299) return emptyList()
        val array = json?.optJSONArray("channels") ?: return emptyList()
        return (0 until array.length()).map { array.getJSONObject(it) }.map { MessengerChannel(it.optString("channel"), it.optString("label")) }
            .filter { it.channel in setOf("max", "vk", "telegram") }
    }

    /** Новый запрос входа через мессенджер: ссылка на бота и число, которое человек выберет в боте. */
    fun startMessengerLogin(channel: String): MessengerLoginStart {
        val (status, json) = exchange("POST", "/auth/messenger/start", JSONObject().put("channel", channel).put("deviceLabel", "Urbelyx Staff Android"))
        if (status !in 200..299 || json == null) throw failure(status, json)
        return MessengerLoginStart(json.getString("requestToken"), json.getInt("matchCode"), json.optString("expiresAt"), json.getString("link"))
    }

    /** null — человек ещё не ответил в боте; результат — вход выполнен; исключение 410 — отклонён или устарел. */
    fun pollMessengerLogin(requestToken: String): StaffAppLoginResult? {
        val (status, json) = exchange("POST", "/auth/messenger/poll", JSONObject().put("requestToken", requestToken))
        if (status == 202) return null
        if (status !in 200..299 || json == null) throw failure(status, json)
        return parseLogin(json)
    }

    private fun post(path: String, body: JSONObject): StaffAppLoginResult {
        val (status, json) = exchange("POST", path, body)
        if (status !in 200..299 || json == null) throw failure(status, json)
        return parseLogin(json)
    }

    private fun failure(status: Int, root: JSONObject?): StaffAppLoginException {
        val error = runCatching { root?.getJSONObject("error") }.getOrNull()
        return StaffAppLoginException(
            status = status,
            code = error?.optString("code").orEmpty(),
            message = error?.optString("message")?.takeIf(String::isNotBlank) ?: "Ошибка сервера ($status)",
            challengeToken = root?.optString("challengeToken")?.takeIf(String::isNotBlank),
        )
    }

    private fun parseLogin(json: JSONObject): StaffAppLoginResult {
        val token = json.getString("accessToken")
        val user = json.getJSONObject("user")
        return when (val type = json.getString("accountType")) {
            "worker" -> StaffAppLoginResult(
                accountType = type,
                workerSession = WorkerSession(token, user.optString("login"), user.optString("displayName")),
            )
            "staff" -> {
                val capabilityArray = json.optJSONArray("capabilities")
                val departmentArray = json.optJSONArray("departmentIds")
                StaffAppLoginResult(
                    accountType = type,
                    staffSession = StaffMobileSession(
                        token = token,
                        id = user.optLong("id"),
                        login = user.optString("login"),
                        displayName = user.optString("displayName"),
                        capabilities = capabilityArray?.let { array -> (0 until array.length()).map(array::getString).toSet() } ?: emptySet(),
                        departmentIds = departmentArray?.let { array -> (0 until array.length()).map(array::getLong) } ?: emptyList(),
                    ),
                )
            }
            else -> throw IllegalStateException("Неизвестный тип учётной записи")
        }
    }

    private fun exchange(method: String, path: String, body: JSONObject?): Pair<Int, JSONObject?> {
        val connection = openConnection(URL("$root/api/staff-app/v1$path"))
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-store")
            connection.setRequestProperty("X-Staff-App-Version", appVersionName)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.use { input ->
                    val output = ByteArrayOutputStream()
                    input.copyTo(output)
                    output.toString(Charsets.UTF_8.name())
                }.orEmpty()
            val responseJson = runCatching { JSONObject(response) }.getOrNull()
            StaffAppUpdate.from(responseJson ?: JSONObject(), mandatory = status == 426)?.let { onAppUpdate?.invoke(it) }
            return status to responseJson
        } finally {
            connection.disconnect()
        }
    }
}

class StaffAppLoginException(
    val status: Int,
    val code: String,
    override val message: String,
    val challengeToken: String? = null,
) : Exception(message)
