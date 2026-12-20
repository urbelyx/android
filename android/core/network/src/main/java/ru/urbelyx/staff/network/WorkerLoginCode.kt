package ru.urbelyx.staff.network

/** Одноразовый код входа исполнителя: 8 цифр из карточки исполнителя в панели или QR `URBELYX-STAFF-LOGIN:<цифры>`. */
object WorkerLoginCode {
    const val QR_PREFIX = "URBELYX-STAFF-LOGIN:"
    const val LENGTH = 8

    /** Цифры кода или null. Пробелы и дефисы, которые человек ставит при вводе, убираются; чужие QR не принимаются. */
    fun parse(raw: String?): String? {
        val text = raw?.trim() ?: return null
        val body = if (text.startsWith(QR_PREFIX, ignoreCase = true)) text.substring(QR_PREFIX.length) else text
        val digits = body.filterNot { it == ' ' || it == '-' }
        return digits.takeIf { it.length == LENGTH && it.all(Char::isDigit) }
    }

    /** Для поля ввода: только цифры, не больше восьми. */
    fun typed(input: String): String = input.filter(Char::isDigit).take(LENGTH)
}
