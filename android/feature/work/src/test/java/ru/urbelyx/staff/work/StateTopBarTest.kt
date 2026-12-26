package ru.urbelyx.staff.work

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.ui.StaffUiTheme

/** Узкий телефон, шрифт 1,3, сервер не отвечает: и заголовок, и «данные старые» читаются. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class StateTopBarTest {
    @get:Rule val compose = createComposeRule()

    private fun assertWhole(title: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(title).assertIsDisplayed().fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        assertFalse("«$title» обрезан", layouts.single().isLineEllipsized(0))
    }

    private fun show(title: String, network: HeaderNetwork, onNetwork: () -> Unit = {}) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) { StaffUiTheme {
            StateTopBar(title, "Все службы · Учебный Диспетчер", network, onNetwork, onMenu = {}) {
                IconButton({}) { Icon(Icons.Default.Add, "Новая заявка") }
                IconButton({}) { Icon(Icons.Default.Refresh, "Обновить") }
            }
        } }
    }

    @Test fun queueTitleFitsWhenTheCoreIsSilent() {
        var opened = 0
        show("Очередь", HeaderNetwork(offline = false, stale = true, pending = 0, failed = 0)) { opened++ }
        assertWhole("Очередь")
        compose.onNodeWithText("Данные старые · Все службы · Учебный Диспетчер").assertIsDisplayed()
        compose.onNodeWithTag("network_chip").performClick()
        assertEquals(1, opened)
    }

    @Test fun longerTitleFitsWithUnsentWork() {
        show("На проверке", HeaderNetwork(offline = true, stale = true, pending = 3, failed = 0))
        assertWhole("На проверке")
        compose.onNodeWithText("Нет сети · 3 · Все службы · Учебный Диспетчер").assertIsDisplayed()
    }

    @Test fun nothingExtraWhenAllIsWell() {
        show("Очередь", HeaderNetwork(offline = false, stale = false, pending = 0, failed = 0))
        compose.onNodeWithText("Все службы · Учебный Диспетчер").assertIsDisplayed()
        compose.onNodeWithContentDescription("В сети, всё отправлено", useUnmergedTree = true).assertExists()
    }
}
