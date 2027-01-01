package ru.urbelyx.staff.work

import android.view.View
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Клавиатура и закреплённые строки меняют высоту по кадрам: докручиваем, когда она остановилась. */
private const val KEYBOARD_SETTLE_MS = 80L

/**
 * Пока внутри печатают, всё обведённое остаётся на виду: сама прокрутка держит только строку с курсором, а кнопка под полем уходит
 * под клавиатуру. Докручиваем, когда выросла клавиатура, само поле или уменьшилось место под список ([viewport], его высота).
 * Прокрутку рукой не отменяем.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun keepInView(viewport: () -> Int = { 0 }): Modifier {
    val requester = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var height by remember { mutableIntStateOf(0) }
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    // До Android 15 клавиатура сжимает само окно, а её отступ для приложения остаётся нулём: следим и за высотой окна.
    val view = LocalView.current
    var window by remember { mutableIntStateOf(view.height) }
    DisposableEffect(view) {
        val listener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> window = v.height }
        view.addOnLayoutChangeListener(listener)
        onDispose { view.removeOnLayoutChangeListener(listener) }
    }
    LaunchedEffect(focused, keyboard, density) {
        if (focused) snapshotFlow { listOf(keyboard.getBottom(density), viewport(), height, window) }.collectLatest { delay(KEYBOARD_SETTLE_MS); requester.bringIntoView() }
    }
    return Modifier.bringIntoViewRequester(requester).onFocusChanged { focused = it.hasFocus }.onSizeChanged { height = it.height }
}

/** Появившееся [message] показываем целиком, даже если его место уже прокручено за край. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun showWhenSaid(message: Any?): Modifier {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(message) { if (message != null) { delay(KEYBOARD_SETTLE_MS); requester.bringIntoView() } }
    return Modifier.bringIntoViewRequester(requester)
}
