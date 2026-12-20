package ru.urbelyx.staff.work

import java.io.File

/**
 * Записка «по этой заявке открыта камера, снимок пишется в такой-то файл». Лежит рядом со снимками в кэше приложения.
 *
 * Зачем: если Android выгрузил приложение, пока открыта камера (частое на недорогих телефонах), ответ камеры
 * возвращается раньше, чем снова открывается экран заявки, и терялся — файл со снимком оставался в кэше,
 * а к заявке не прикреплялся. Теперь экран заявки при открытии сам забирает снимок по записке.
 * Записка — единственный источник правды: снимок прикрепляет тот, кто первым её забрал, поэтому дубля не будет.
 */
class CameraCaptureJournal(private val directory: File) {
    private fun entry(applicationId: Long) = File(directory, "pending-$applicationId")

    /** Камера открыта для заявки; снимок будет в файле [fileName] этого же каталога. */
    fun remember(applicationId: Long, fileName: String) {
        require(SAFE_NAME.matches(fileName)) { "Unexpected camera file name" }
        directory.mkdirs()
        entry(applicationId).writeText(fileName)
    }

    /**
     * Забрать снимок заявки: имя файла, если камера успела его записать, иначе null.
     * Записка удаляется в любом случае; пустой файл (камеру закрыли без снимка) удаляется тоже.
     */
    fun take(applicationId: Long): String? {
        val entry = entry(applicationId)
        if (!entry.isFile) return null
        val name = runCatching { entry.readText().trim() }.getOrNull()
        entry.delete()
        if (name == null || !SAFE_NAME.matches(name)) return null
        val photo = File(directory, name)
        if (photo.canonicalFile.parentFile != directory.canonicalFile) return null
        if (photo.isFile && photo.length() > 0) return name
        photo.delete()
        return null
    }

    private companion object {
        val SAFE_NAME = Regex("^staff-photo-[A-Za-z0-9_-]+\\.jpg$")
    }
}
