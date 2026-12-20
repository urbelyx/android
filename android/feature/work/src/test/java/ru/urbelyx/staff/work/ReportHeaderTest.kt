package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.ui.Tone

/** Плашка «Возвращён на доработку» не переносится на две строки и не залезает на имя исполнителя. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ReportHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun longStateStaysOnOneLineNextToLongName() {
        compose.setContent {
            androidx.compose.foundation.layout.Box(Modifier.width(328.dp)) {
                ReportHeader("Константинопольский Александр Владимирович", "Возвращён на доработку", Tone.RETURNED)
            }
        }
        val name = compose.onNodeWithTag("report_worker_name").getBoundsInRoot()
        val pill = compose.onNodeWithTag("report_state").getBoundsInRoot()
        assertTrue("плашка выше одной строки: ${pill.bottom - pill.top}", pill.bottom - pill.top < 32.dp)
        assertTrue("имя заходит под плашку: ${name.right} > ${pill.left}", name.right <= pill.left)
    }
}
