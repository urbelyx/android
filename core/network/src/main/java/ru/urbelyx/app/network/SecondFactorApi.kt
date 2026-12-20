package ru.urbelyx.app.network

import org.json.JSONObject
import ru.urbelyx.app.model.SecondFactorSetup
import ru.urbelyx.app.model.SecondFactorState

// Второй шаг входа (договор 0.14.0): код из приложения-аутентификатора, 6 цифр.

fun PlatformApi.secondFactor(token: String): SecondFactorState =
    call("GET", "/auth/second-factor", token).let { SecondFactorState(it.optBoolean("enabled"), it.optBoolean("required")) }

/** Новый секрет; прежний неподтверждённый теряется. Уже подключён — 409. */
fun PlatformApi.startSecondFactorSetup(token: String): SecondFactorSetup =
    call("POST", "/auth/second-factor/setup", token).let { SecondFactorSetup(it.getString("secret"), it.getString("uri")) }

/** Неверный код — 400 `invalid_code`. */
fun PlatformApi.confirmSecondFactor(token: String, code: String) {
    call("POST", "/auth/second-factor/confirm", token, JSONObject().put("code", code))
}

/** Сбросить второй шаг сотрудника (потерян телефон). Право people.manage. */
fun PlatformApi.resetSecondFactor(token: String, personId: String) {
    call("DELETE", "/people/${personId.path()}/second-factor", token)
}
