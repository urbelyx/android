package ru.urbelyx.app.network

import org.json.JSONObject

/**
 * Ошибка ядра по договору: `{ code, message, requestId }`.
 * [status] 0 — сервер не ответил (нет сети, таймаут).
 */
class ApiError(val status: Int, val code: String, override val message: String, val requestId: String? = null) : Exception(message) {
    /** Ключ входа больше не действует: нужно войти заново. */
    val signedOut: Boolean get() = status == 401

    /** Задача уже изменилась на сервере (кто-то успел раньше). */
    val conflict: Boolean get() = status == 409

    val offline: Boolean get() = status == 0

    /** Задачу уже изменили после того, как её открыли: нужно обновить карточку. */
    val staleVersion: Boolean get() = code == "stale_version"

    companion object {
        fun from(status: Int, body: String): ApiError {
            val json = runCatching { JSONObject(body) }.getOrNull()
            val code = json?.optString("code").orEmpty().ifBlank { "http_$status" }
            val message = json?.optString("message").orEmpty().ifBlank { defaultMessage(status) }
            return ApiError(status, code, message, json?.optString("requestId")?.ifBlank { null })
        }

        fun offline(cause: Throwable): ApiError =
            ApiError(0, "offline", "Нет связи с сервером. Проверьте интернет и попробуйте ещё раз.").also { it.initCause(cause) }

        private fun defaultMessage(status: Int): String = when (status) {
            401 -> "Вход больше не действует. Войдите заново."
            403 -> "Нет права на это действие."
            404 -> "Не найдено."
            409 -> "Задачу уже изменили. Обновите карточку."
            429 -> "Слишком много попыток. Подождите 15 минут."
            in 500..599 -> "Ошибка на сервере. Попробуйте позже."
            else -> "Ошибка сервера ($status)."
        }
    }
}
