package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Экран обновился сам: нажатие не достаётся кнопке, которая встала под палец. Время задаёт проверка. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class SettledTapsTest {
    @get:Rule val compose = createComposeRule()
    private var now = 10_000L
    private val screen = mutableStateOf("заявка")
    private val rows = mutableStateOf(listOf("вернуть"))
    private val hits = mutableListOf<String>()

    private fun show(appeared: Boolean = false) = compose.setContent {
        CompositionLocalProvider(LocalUptime provides { now }) {
            Column(Modifier.fillMaxSize().testTag("root").settledTaps(screen.value, rows.value, appeared)) {
                rows.value.forEach { name -> Box(Modifier.fillMaxWidth().height(80.dp).clickable { hits += name }) }
            }
        }
    }

    private fun tap() { compose.onNodeWithTag("root").performTouchInput { click(Offset(100f, 60f)) }; compose.waitForIdle() }
    private fun signalComes() { rows.value = listOf("принять сигнал") + rows.value; compose.waitForIdle() }

    @Test fun theArrivedButtonIsNotPressedAtOnceButWorksLater() {
        show(); tap()
        assertEquals(listOf("вернуть"), hits)
        now += 5_000; signalComes()
        now += 300; tap()
        assertEquals(listOf("вернуть"), hits)
        now += SETTLE_MS; tap()
        assertEquals(listOf("вернуть", "принять сигнал"), hits)
    }

    @Test fun fingerPutDownBeforeTheChangeDoesNotPressEither() {
        show(); now += 5_000
        compose.onNodeWithTag("root").performTouchInput { down(Offset(100f, 60f)) }
        now += 100; signalComes(); now += SETTLE_MS * 2
        compose.onNodeWithTag("root").performTouchInput { up() }
        compose.waitForIdle()
        assertTrue(hits.isEmpty())
    }

    @Test fun aButtonThatMovedUpAfterTheSignalLeftIsGuardedToo() {
        rows.value = listOf("передать сигнал", "принять отчёт")
        show(); now += 5_000
        rows.value = listOf("принять отчёт"); compose.waitForIdle(); tap()
        assertTrue(hits.isEmpty())
    }

    @Test fun secondTapOfADoubleTapDoesNotReachTheOpenedScreen() {
        show(); now += 5_000
        screen.value = "карточка"; rows.value = listOf("начать"); compose.waitForIdle()
        now += 150; tap()
        assertTrue(hits.isEmpty())
        now += OPENED_MS; tap()
        assertEquals(listOf("начать"), hits)
    }

    /** Проверка 28.12: шесть касаний подряд по строке списка нажимали «Начать» в открывшейся карточке. */
    @Test fun aSeriesOfTapsWaitsForAPause() {
        show(); now += 5_000
        screen.value = "карточка"; rows.value = listOf("начать"); compose.waitForIdle()
        repeat(6) { now += 200; tap() }
        assertTrue(hits.isEmpty())
        // Карточка догрузилась посреди серии.
        now += 100; rows.value = listOf("начать", "отчёт"); compose.waitForIdle()
        repeat(6) { now += 200; tap() }
        assertTrue(hits.isEmpty())
        now += SERIES_MS; tap()
        assertEquals(listOf("начать"), hits)
    }

    @Test fun aSeriesDoesNotProlongAnOrdinaryShift() {
        val shift = ScreenShift()
        shift.shown("a", 1, 0); shift.shown("a", 2, 5_000)
        assertTrue(shift.meantForOther(5_700)); assertFalse(shift.meantForOther(5_800))
    }

    @Test fun aWindowThatOpenedByItselfWaitsForTheFirstPress() {
        show(appeared = true); tap()
        assertTrue(hits.isEmpty())
        now += SETTLE_MS; tap()
        assertEquals(listOf("вернуть"), hits)
    }

    @Test fun scrollingIsNeverHeld() {
        lateinit var list: LazyListState
        compose.setContent {
            CompositionLocalProvider(LocalUptime provides { now }) {
                list = rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().testTag("root").settledTaps("a", 1, appeared = true), list) { items(60) { Box(Modifier.fillMaxWidth().height(80.dp)) } }
            }
        }
        compose.onNodeWithTag("root").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue(list.firstVisibleItemIndex > 0)
    }

    @Test fun quietSignalUpdateDoesNotHoldTheScreen() {
        val shift = ScreenShift()
        shift.shown("a", 1, 0); shift.shown("a", 1, 5_000)
        assertFalse(shift.meantForOther(5_100))
        shift.shown("a", 2, 6_000)
        assertTrue(shift.meantForOther(6_100)); assertTrue(shift.meantForOther(5_900)); assertFalse(shift.meantForOther(6_800))
    }
}
