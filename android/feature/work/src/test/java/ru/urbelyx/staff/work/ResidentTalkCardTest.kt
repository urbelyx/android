package ru.urbelyx.staff.work

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ResidentMessage
import ru.urbelyx.staff.network.ResidentTalk
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Переписка с жителем в карточке: что видно, кому доступно «Прочитано», повтор после ошибки. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1200dp-xxhdpi")
class ResidentTalkCardTest {
    @get:Rule val compose = createComposeRule()

    private fun message(id: String, resident: Boolean, text: String, call: Boolean = false) =
        ResidentMessage(id, resident, call, text, if (resident) "" else "Анна", "2026-11-19T09:00:00Z", emptyList())
    private val talk = ResidentTalk(true, listOf(message("1", false, "Когда вы дома?"), message("2", true, "После шести"), message("3", true, "", call = true)), 2, "Опять течёт")

    @Test fun messagesRatingAndRead() {
        var read = 0
        var canRead by mutableStateOf(true)
        compose.setContent { StaffUiTheme { ResidentTalkCard(ResidentTalkState(talk, false) {}, true, { _, _ -> ByteArray(0) }, if (canRead) ({ read++ }) else null) } }
        compose.onNodeWithText("После шести").assertIsDisplayed()
        compose.onNodeWithText("Просит связаться с ним по этой заявке.").assertIsDisplayed()
        compose.onNodeWithText("Оценка жителя: 2 из 5").assertIsDisplayed()
        compose.onNodeWithTag("resident_talk_read").performClick()
        assertEquals(1, read)
        canRead = false
        compose.onAllNodesWithTag("resident_talk_read").assertCountEquals(0)
    }

    @Test fun failureOffersRetryAndNoChatMakesNoRequest() {
        val calls = AtomicInteger()
        var id by mutableStateOf<Long?>(null)
        compose.setContent { StaffUiTheme {
            val state = rememberResidentTalk(id, 0) { if (calls.getAndIncrement() == 0) throw IOException("нет связи") else talk }
            if (state.visible) ResidentTalkCard(state, true, { _, _ -> ByteArray(0) }, null)
        } }
        compose.waitForIdle()
        assertEquals(0, calls.get())
        id = 41
        // Обращение к узлам и двигает экран: без него новый id до карточки не дойдёт.
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Повторить").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, calls.get())
        compose.onNodeWithText("Повторить").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("После шести").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(2, calls.get())
    }
}
