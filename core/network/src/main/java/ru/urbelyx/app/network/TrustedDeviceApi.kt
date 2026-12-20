package ru.urbelyx.app.network

import org.json.JSONObject
import ru.urbelyx.app.model.DeviceInfo
import ru.urbelyx.app.model.LoginRequest
import ru.urbelyx.app.model.TrustedDevice

// Доверенный телефон и подтверждение входа в панель (договор 0.16.0).

/** Пока телефон ждёт подтверждения — опрашивать. Первый ответ approved один раз приносит [TrustedDevice.secret]. */
fun PlatformApi.trustedDevice(token: String): TrustedDevice = call("GET", "/me/trusted-device", token).let {
    TrustedDevice(it.optString("state", "none"), it.optStringOrNull("waitingFor"), it.optStringOrNull("message"), it.optStringOrNull("secret"))
}

/** Секрет потерян (очистили данные): телефон снова ждёт подтверждения. */
fun PlatformApi.resetTrustedDevice(token: String) { call("POST", "/me/trusted-device/reset", token, JSONObject()) }

/** Входы в панель, которые ждут ответа «Это вы?». */
fun PlatformApi.loginRequests(token: String): List<LoginRequest> = call("GET", "/me/login-requests", token).items { o ->
    val choices = o.getJSONArray("choices")
    LoginRequest(o.getString("id"), o.optString("where"), (0 until choices.length()).map { choices.getString(it) },
        o.optString("createdAt"), o.optString("expiresAt"))
}

/** «Это я» с нажатым числом или «Нет». Не то число ядро считает отказом. */
fun PlatformApi.decideLoginRequest(token: String, id: String, approve: Boolean, number: String?) {
    val body = JSONObject().put("decision", if (approve) "approve" else "deny")
    if (approve && number != null) body.put("number", number)
    call("POST", "/me/login-requests/${id.path()}", token, body)
}

/** Телефоны сотрудников, ждущие подтверждения (право people.manage). */
fun PlatformApi.pendingDevices(token: String): List<DeviceInfo> = call("GET", "/people/devices", token).items { o ->
    DeviceInfo(o.getString("id"), o.optString("personId"), o.optString("personName"), o.optString("name"), o.optString("state"), o.optString("createdAt"))
}

fun PlatformApi.approveDevice(token: String, personId: String, deviceId: String) {
    call("POST", "/people/${personId.path()}/devices/${deviceId.path()}/approve", token, JSONObject())
}

private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else optString(key).ifBlank { null }
