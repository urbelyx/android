package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * После входа меню должно быть закрыто. Раньше до входа меню было пустым (ширина 0), и когда после входа
 * появлялось содержимое, Material 3 оставлял его выдвинутым: первое нажатие уходило в затемнение.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DrawerStartsClosedTest {
    @get:Rule val compose = createComposeRule()
    private fun scrimNodes() = compose.onAllNodesWithContentDescription("Close navigation menu", useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun drawerStaysClosedAfterSignIn() {
        var signedIn by mutableStateOf(false)
        compose.setContent {
            val state = key(signedIn) { rememberDrawerState(DrawerValue.Closed) }
            ModalNavigationDrawer(drawerState = state, gesturesEnabled = state.isOpen, drawerContent = {
                if (signedIn) ModalDrawerSheet(Modifier.width(300.dp)) { Text("Мои заявки") } else ModalDrawerSheet(Modifier.width(300.dp)) { }
            }) { Text("content") }
        }
        compose.waitForIdle()
        signedIn = true
        compose.waitForIdle()
        assertEquals(0, scrimNodes())
    }
}
