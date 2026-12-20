package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.TopBar

/**
 * Как в WorkApp: состояние меню заводится заново при входе (key по сессии), шапка появляется после восстановления входа.
 * Раньше кнопка «Меню» после этого открывала прежнее состояние, и меню не выезжало.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MenuOpensAfterRestoreTest {
    @get:Rule val compose = createComposeRule()
    private fun scrims() = compose.onAllNodesWithContentDescription("Close navigation menu", useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun menuOpensAfterSessionRestored() {
        var login by mutableStateOf<String?>(null)
        compose.setContent {
            val drawerState = key(login) { rememberDrawerState(DrawerValue.Closed) }
            val (openMenu, _) = rememberMenuActions(drawerState)
            ModalNavigationDrawer(drawerState = drawerState, gesturesEnabled = drawerState.isOpen, drawerContent = {
                ModalDrawerSheet(Modifier.width(300.dp)) { if (login != null) Text("Профиль") }
            }) {
                Scaffold(topBar = { if (login != null) TopBar("Очередь", login, onMenu = openMenu) }) { Text("content") }
            }
        }
        compose.waitForIdle()
        login = "leader"
        compose.waitForIdle()
        compose.onNodeWithTag("nav_menu").performClick()
        compose.waitForIdle()
        assertEquals(1, scrims())
    }
}
