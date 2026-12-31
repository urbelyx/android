package ru.urbelyx.staff.work

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffSignal
import ru.urbelyx.staff.network.WorkerApplication

/** Столько после сдвига нажатия не принимаются: человек целился в то, что было на этом месте раньше. */
internal const val SETTLE_MS = 800L
/** Экран открыл сам человек, и он это видит: пережидаем только второе касание двойного нажатия по строке списка. */
internal const val OPENED_MS = 500L
/** Человек продолжает быстро стучать по строке, которая уже открылась: касания той же серии идут чаще этого. */
internal const val SERIES_MS = 300L

/** Часы нажатий; в проверках подменяются. */
internal val LocalUptime = staticCompositionLocalOf<() -> Long> { SystemClock::uptimeMillis }

/** Помнит, до какого времени нажатие относится к тому, что стояло здесь раньше. */
internal class ScreenShift(private val movedAtOnce: Boolean = false) {
    private var shown: Pair<Any?, Any?>? = null
    private var until: Long? = null
    private var opened = false

    fun shown(screen: Any?, content: Any?, now: Long) {
        val before = shown
        shown = screen to content
        // Карточка догружается сразу после открытия: серия касаний от этого не прерывается.
        if (before != null && before.first != screen) opened = true
        else if (before != null && before.second != content && now >= (until ?: 0)) opened = false
        when {
            before == null -> if (movedAtOnce) until = now + SETTLE_MS
            before.first != screen -> until = now + OPENED_MS
            before.second != content -> until = now + SETTLE_MS
        }
    }

    /** Палец опустили до сдвига или сразу после него: это нажатие предназначалось прежней кнопке. */
    fun meantForOther(pressedAt: Long): Boolean {
        val end = until ?: return false
        if (pressedAt >= end) return false
        // Серия касаний, которой открыли экран, ещё идёт: ждём паузу, а не истечения полсекунды. Первое же нажатие после паузы работает.
        if (opened) until = maxOf(end, pressedAt + SERIES_MS)
        return true
    }
}

/**
 * Экран обновляется сам, и новая кнопка могла встать под палец на место другой. [content] — то, от чего зависит, что где стоит.
 * Листать можно всегда, не принимается только само нажатие. [appeared]: окно открылось само, поэтому и первое нажатие не его.
 */
@Composable
internal fun Modifier.settledTaps(screen: Any?, content: Any?, appeared: Boolean = false): Modifier {
    val clock = LocalUptime.current
    val shift = remember { ScreenShift(appeared) }
    SideEffect { shift.shown(screen, content, clock()) }
    return pointerInput(shift, clock) {
        val pressed = mutableMapOf<PointerId, Long>()
        awaitPointerEventScope {
            while (true) {
                val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                changes.forEach { change ->
                    if (change.changedToDown()) pressed[change.id] = clock()
                    else if (change.changedToUpIgnoreConsumed() && pressed.remove(change.id)?.let(shift::meantForOther) == true) change.consume()
                }
                if (changes.none { it.pressed }) pressed.clear()
            }
        }
    }
}

/** От чего зависит место и набор кнопок сигнала: «Кто делает» стоит над кнопками, и новая строка их сдвигает. Время следующего вызова и число получателей сюда не входят. */
internal fun List<StaffSignal>.look(): List<Any> = map { signal ->
    listOf(signal.id, signal.state, signal.canAccept, signal.canRelease, signal.canConfirm, signal.confirmed, signal.dangers.size,
        signal.works.map { listOf(it.taskId, it.status, it.assigned, it.assigneeName, it.away, it.lastActionAt != null) })
}

/** Строки списка в том порядке, в каком они на экране: авария и просрочка двигают заявку, не меняя её статуса. */
internal fun List<WorkerApplication>.rows(): List<Any> = map { Triple(it.id, it.status, it.priority) }

@JvmName("foremanRows")
internal fun List<ForemanApplication>.rows(): List<Any> = map { Triple(it.id, it.status, it.priority) }
