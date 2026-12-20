package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.ui.Req
import ru.urbelyx.staff.design.ui.RequestCard
import ru.urbelyx.staff.design.ui.Tone

/**
 * Номера заявок ИРКЦ длинные (IRKC-20261122-875B3742D403). Раньше номер занимал строку целиком, а срок сокращался:
 * «Через 2 дня, 25 ноя…», при крупном шрифте — «Без с…». Срок должен быть виден полностью, сокращается номер.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class RequestCardDeadlineTest {
    @get:Rule val compose = createComposeRule()

    private fun dueEllipsized(): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("Через 2 дня, 25 ноября", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.first().isLineEllipsized(0)
    }

    @Test fun deadlineIsShownInFullNextToLongNumber() {
        compose.setContent {
            val density = androidx.compose.ui.platform.LocalDensity.current
            // Крупный шрифт 1.3 — как в настройках телефона у части сотрудников.
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1.3f)) {
            Box(Modifier.fillMaxWidth()) {
                RequestCard(Req(number = "IRKC-20261122-875B3742D403", topic = "Возобновление электроснабжения", address = "ул. Электрическая, д. 694, кв. 38",
                    due = "Через 2 дня, 25 ноября", status = "Новая", tone = Tone.NEW), Modifier.padding(horizontal = 16.dp).fillMaxWidth())
            }
            }
        }
        assertFalse("срок сокращён рядом с длинным номером", dueEllipsized())
    }
}
