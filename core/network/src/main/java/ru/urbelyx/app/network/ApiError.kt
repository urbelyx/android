package ru.urbelyx.app.network

import org.json.JSONObject
import ru.urbelyx.app.model.AppVersion

/**
 * Ошибка ядра по договору: `{ code, message, requestId }`.
 * [status] 0 — сервер не ответил (нет сети, таймаут).
 */
class ApiError(
    val status: Int, val code: String, override val message: String, val requestId: String? = null,
    /** При 426: где взять новую версию. */
    val update: AppVersion? = null,
) : Exception(message) {
    /** Эта сборка устарела: ядро её больше не обслуживает. */
    val updateRequired: Boolean get() = status == 426

    /** Ключ входа больше не действует: нужно войти заново. */
    val signedOut: Boolean get() = status == 401

    /** Задача уже изменилась на сервере (кто-то успел раньше). */
    val conflict: Boolean get() = status == 409

    val offline: Boolean get() = status == 0

    /** Задачу уже изменили после того, как её открыли: нужно обновить карточку. */
    val staleVersion: Boolean get() = code == "stale_version"

    /** Вход по паролю: нужен код из приложения-аутентификатора. */
    val secondFactorRequired: Boolean get() = code == "second_factor_required"

    /** Код из приложения-аутентификатора не подошёл. */
    val invalidCode: Boolean get() = code == "invalid_code"

    /** Телефон ждёт подтверждения начальника: до этого ядро отвечает только на «кто я», выход и состояние телефона. */
    val deviceApprovalRequired: Boolean get() = code == "device_approval_required"

    /** Для роли обязателен второй шаг входа, а он не подключён: до подключения работать нельзя. */
    val secondFactorSetupRequired: Boolean get() = code == "second_factor_setup_required"

    companion object {
        fun from(status: Int, body: String): ApiError {
            val json = runCatching { JSONObject(body) }.getOrNull()
            val code = json?.optString("code").orEmpty().ifBlank { "http_$status" }
            val message = json?.optString("message").orEmpty().ifBlank { defaultMessage(status) }
            val update = json?.optJSONObject("update")?.let { runCatching { it.toAppVersion() }.getOrNull() }
            return ApiError(status, code, message, json?.optString("requestId")?.ifBlank { null }, update)
        }

        fun offline(cause: Throwable): ApiError =
            ApiError(0, "offline", "Нет связи с сервером. Проверьте интернет и попробуйте ещё раз.").also { it.initCause(cause) }

        private fun defaultMessage(status: Int): String = when (status) {
            401 -> "Вход больше не действует. Войдите заново."
            403 -> "Нет права на это действие."
            404 -> "Не найдено."
            413 -> "Снимок слишком большой."
            415 -> "Такой файл не подходит: нужен снимок JPEG или PNG."
            426 -> "Эта версия приложения устарела. Установите новую."
            409 -> "Заявку уже изменили. Обновите карточку."
            429 -> "Слишком много попыток. Подождите минуту и попробуйте снова."
            in 500..599 -> "Ошибка на сервере. Попробуйте позже."
            else -> "Что-то пошло не так. Попробуйте ещё раз."
        }
    }
}
