package ru.urbelyx.staff.network

import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Экраны и офлайн-очередь приложения работают с числовыми номерами, а ядро — с UUID.
 * Заявка: число = короткий номер задачи (`number`), он же виден людям. Сотрудник, служба, фото:
 * число выводится из UUID (одинаково при каждом запуске), обратный путь — по уже полученным спискам.
 */
object CoreIds {
    private val tasks = ConcurrentHashMap<Long, TaskRef>()
    private val others = ConcurrentHashMap<Long, String>()

    data class TaskRef(val id: String, val version: Int)

    fun number(uuid: String): Long {
        val value = UUID.fromString(uuid)
        return ((value.mostSignificantBits xor value.leastSignificantBits) and 0x1F_FFFF_FFFF_FFFFL).coerceAtLeast(1L)
            .also { others[it] = uuid }
    }

    fun uuid(number: Long): String? = others[number]

    /** Запомнить задачу: номер → UUID и последняя увиденная версия (для `expectedVersion`). */
    fun remember(task: JSONObject): Long {
        val number = task.optLong("number")
        tasks[number] = TaskRef(task.getString("id"), task.optInt("version", 1))
        return number
    }

    fun task(number: Long): TaskRef? = tasks[number]

    internal fun clear() { tasks.clear(); others.clear() }
}
