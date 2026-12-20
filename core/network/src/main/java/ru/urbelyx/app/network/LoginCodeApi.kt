package ru.urbelyx.app.network

import org.json.JSONObject
import ru.urbelyx.app.model.LoginCode
import ru.urbelyx.app.model.Session

// Вход работника по коду от мастера (договор 0.15.0): 8 цифр или QR, 10 минут, один раз.

/** Неверный, использованный и просроченный код — одинаково 401 `invalid_code`. Приставку из QR ядро принимает само. */
fun PlatformApi.loginByCode(code: String): Session =
    call("POST", "/auth/code", null, withDevice(JSONObject().put("code", code).put("client", "android"))).toSession()

/** Выдать работнику код входа (право people.manage). Новый код отменяет прежний неиспользованный. */
fun PlatformApi.issueLoginCode(token: String, personId: String): LoginCode =
    call("POST", "/people/${personId.path()}/login-code", token).let { LoginCode(it.getString("code"), it.getString("expiresAt"), it.getString("qr")) }

/** Из текста QR или набранного достаём 8 цифр; чужой QR — null. */
fun loginCodeDigits(text: String): String? {
    val t = text.trim()
    val body = if (t.startsWith(QR_PREFIX)) t.removePrefix(QR_PREFIX) else t
    if (body.any { !it.isDigit() && it != ' ' && it != '-' }) return null
    return body.filter(Char::isDigit).takeIf { it.length == 8 }
}

private const val QR_PREFIX = "URBELYX-STAFF-LOGIN:"
