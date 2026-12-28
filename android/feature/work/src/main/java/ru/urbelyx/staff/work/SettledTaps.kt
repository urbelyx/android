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
import ru.urbelyx.staff.network.StaffSignal

/** Столько после сдвига нажатия не принимаются: человек целился в то, что было на этом месте раньше. */
internal const val SETTLE_MS = 800L

/** Часы нажатий; в проверках подменяются. */
internal val LocalUptime = staticCompositionLocalOf<() -> Long> { SystemClock::uptimeMillis }

/** Помнит, когда экран сдвинулся сам. Другой экран сдвигом не считается: его открыл человек. */
internal class ScreenShift(private val movedAtOnce: Boolean = false) {
    private var shown: Pair<Any?, Any?>? = null
    private var movedAt: Long? = null

    fun shown(screen: Any?, content: Any?, now: Long) {
        val before = shown
        shown = screen to content
        when {
            before == null -> if (movedAtOnce) movedAt = now
            before.first != screen -> movedAt = null
            before.second != content -> movedAt = now
        }
    }

    /** Палец опустили до сдвига или сразу после него: это нажатие предназначалось прежней кнопке. */
    fun meantForOther(pressedAt: Long): Boolean = movedAt?.let { pressedAt < it + SETTLE_MS } ?: false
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

/** От чего зависит место и набор кнопок сигнала. Время следующего вызова и число получателей сюда не входят. */
internal fun List<StaffSignal>.look(): List<Any> = map { listOf(it.id, it.state, it.canAccept, it.canRelease, it.canConfirm, it.confirmed, it.dangers.size) }
