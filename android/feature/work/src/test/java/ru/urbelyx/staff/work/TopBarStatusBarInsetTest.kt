package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.WindowInsets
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
import ru.urbelyx.staff.design.ui.TopBar

/**
 * На Android 15 (targetSdk 35) окно рисуется под строкой состояния. Верхняя полоса раньше не учитывала её высоту:
 * «Назад» и «Меню» оказывались под часами и нажимались только нижним краем. Кнопки должны начинаться ниже строки состояния.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TopBarStatusBarInsetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun menuButtonStartsBelowStatusBar() {
        compose.setContent { TopBar("Мои заявки", "Исполнитель", onMenu = {}, windowInsets = WindowInsets(top = 32.dp)) }
        val top = compose.onNodeWithTag("nav_menu").getBoundsInRoot().top
        assertTrue("кнопка меню начинается на $top, а строка состояния занимает 32dp", top >= 32.dp)
    }

    @Test fun backButtonStartsBelowStatusBar() {
        compose.setContent { TopBar("QA-1", "Заявка", onBack = {}, windowInsets = WindowInsets(top = 32.dp)) }
        val top = compose.onNodeWithTag("detail_back").getBoundsInRoot().top
        assertTrue("кнопка «Назад» начинается на $top, а строка состояния занимает 32dp", top >= 32.dp)
    }
}
