package ru.urbelyx.staff.work

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

/**
 * Обновление списка без участия человека: пока идёт один запрос, второй ждёт, а ответ, который успел устареть
 * (человек открыл заявку, ответил на предложение, сам нажал «Обновить»), на экран не попадает.
 */
internal class QuietRefresh {
    private val oneAtATime = Mutex()
    private var version = 0

    /** Список меняют или перечитывают другим путём: ответ запроса, который уже в пути, больше не нужен. */
    fun outdated() { version++ }

    suspend fun <T> run(allowed: () -> Boolean, load: suspend () -> T, show: suspend (T) -> Unit) = oneAtATime.withLock {
        if (allowed()) {
            val started = version
            val fresh = load()
            if (allowed() && version == started) show(fresh)
        }
    }
}

/**
 * Промежуток между обновлениями: без связи и при ошибках растёт, после удачи снова обычный.
 * После неудачи к нему добавляется случайная часть, до половины: иначе телефоны, потерявшие ядро в одну секунду,
 * в одну секунду к нему и вернулись бы. [chance] — от 0 до 1.
 */
internal class RefreshPace(private val usual: Long, private val longest: Long, private val chance: () -> Double = Random::nextDouble) {
    private var pause = usual

    /** Сеть вернулась: прежние неудачи больше не в счёт. */
    fun reset() { pause = usual }

    fun next(succeeded: Boolean): Long {
        if (succeeded) { pause = usual; return usual }
        pause = (pause * 2).coerceAtMost(longest)
        return pause + (pause / 2 * chance()).toLong()
    }
}
