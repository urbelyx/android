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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.StaffArea
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.TopBar
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.StaffModule
import ru.urbelyx.staff.offline.WorkerOutboxEntity

/** Найдено на эмуляторе с новым ядром 25.12: администратор после входа видел «Очередь», работник после возвращения связи — «нет сети». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeAfterSignInTest {
    @get:Rule val compose = createComposeRule()

    /** Та же вложенность, что в WorkApp: тема, меню с состоянием по входу, шапка и содержимое в Scaffold. */
    @Test fun adminSeesWorkersRightAfterSignIn() {
        var session by mutableStateOf<StaffMobileSession?>(null)
        var area by mutableStateOf(StaffArea.HOME)
        compose.setContent {
            StaffUiTheme {
                val drawerState = key(session?.id) { rememberDrawerState(DrawerValue.Closed) }
                val (openMenu, _) = rememberMenuActions(drawerState)
                val shown by rememberWorkersShown({ session }, { false }, { area })
                ModalNavigationDrawer(drawerState = drawerState, gesturesEnabled = drawerState.isOpen, drawerContent = { ModalDrawerSheet(Modifier.width(300.dp)) { } }) {
                    Scaffold(topBar = { if (session != null) TopBar(if (shown) "Исполнители" else "Очередь", null, onMenu = openMenu) }) {
                        Text(if (session == null) "вход" else if (shown) "список людей" else "список заявок")
                    }
                }
            }
        }
        compose.onNodeWithText("вход").assertExists()
        session = StaffMobileSession("t", 1, "admin", "Анна", setOf("workers.manage"), emptyList(), listOf(StaffModule("workers", 1, emptySet())))
        compose.waitForIdle()
        compose.onNodeWithText("Исполнители").assertIsDisplayed()
        compose.onNodeWithText("список людей").assertExists()
        area = StaffArea.MORE
        compose.waitForIdle()
        compose.onNodeWithText("список заявок").assertExists()
    }

    @Test fun onlyLostConnectionMarksStaffOffline() {
        assertTrue(lostConnection(java.io.IOException("нет сети"), staff = true))
        assertFalse("ядро ответило отказом", lostConnection(ru.urbelyx.staff.network.WorkerApiException(500, "сбой"), staff = true))
        assertFalse("ещё не вошёл", lostConnection(java.io.IOException("нет сети"), staff = false))
    }

    private fun operation(id: String, state: String) = WorkerOutboxEntity(operationId = id, profileKey = "p", applicationId = 1, kind = "COMPLETE", payload = "", expectedStatus = "in_progress",
        attachmentId = null, state = state, createdAt = 0, attempts = 0, error = null)

    @Test fun listIsRefreshedOnlyWhenSomethingWaitingArrives() {
        assertTrue(newlyDelivered(listOf(operation("a", "SENDING")), listOf(operation("a", "ACKED"))))
        assertFalse("ещё ждёт", newlyDelivered(listOf(operation("a", "PENDING")), listOf(operation("a", "SENDING"))))
        assertFalse("отправлено до открытия", newlyDelivered(emptyList(), listOf(operation("a", "ACKED"))))
        assertFalse("уже учтено", newlyDelivered(listOf(operation("a", "ACKED")), listOf(operation("a", "ACKED"))))
    }
}
