package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ApplicationHandover
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.StaffHandover

/** Передача между службами: кому какие кнопки и слова. Правила проверяет ядро. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1200dp-xxhdpi")
class HandoverCardsTest {
    @get:Rule val compose = createComposeRule()

    private val from = HandoverService("a", "ЖЭУ-1")
    private val to = HandoverService("b", "Аварийная")
    private val done = mutableListOf<String>()
    private val actions = HandoverActions({ done += "accept ${it.number}" }, { h, _ -> done += "decline ${h.number}" }, { done += "withdraw ${it.number}" }, { h, _, _ -> done += "settle ${h.number}" }, { listOf(from, to) })

    private fun handover(number: Long = 41, state: String = "waiting", cause: String = "", answer: String = "", canAnswer: Boolean = false, canWithdraw: Boolean = false, canSettle: Boolean = false) =
        StaffHandover("h$number", state, cause, from.id, from.title, to.id, to.title, "Стояк в подвале", "Анна", "", answer, canAnswer, canWithdraw, canSettle,
            number, "Течь: стояк", "Капает с потолка", "ул. Учебная, 1", "2030-01-02T01:00:00Z", emergency = true)

    private fun application(status: String = "new", handover: ApplicationHandover? = null) = ForemanApplication(41, "№41", status, "normal", "Течь", "ул. Учебная, 1", "", "", "", "",
        1, from.title, null, "", "", handover = handover)

    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) =
        compose.setContent { StaffUiTheme { Column(Modifier.verticalScroll(rememberScrollState())) { content() } } }

    @Test fun incomingShowsTheTaskAndCanBeAccepted() {
        show { HandoverInbox((41L..45L).map { handover(it, canAnswer = true) }, true, null, actions) }
        compose.onNodeWithText("Передачи между службами · 5").performScrollTo()
        compose.onNodeWithText("№41 · Течь: стояк").performScrollTo()
        compose.onNodeWithTag("handover_accept_41").performScrollTo().performClick()
        assertEquals(listOf("accept 41"), done)
        compose.onAllNodesWithTag("handover_withdraw_41").assertCountEquals(0)
        compose.onAllNodesWithTag("handover_settle_41").assertCountEquals(0)
        compose.onAllNodesWithTag("handover_44").assertCountEquals(0)
        compose.onNodeWithTag("handover_all").performScrollTo().performClick()
        compose.onNodeWithTag("handover_45").performScrollTo()
    }

    @Test fun disputeTellsWhyAndOffersOnlyTheDecision() {
        show { HandoverInbox(listOf(handover(state = "dispute", cause = "declined", answer = "Не наш дом", canSettle = true)), true, null, actions) }
        compose.onNodeWithText("Кто делает, решает диспетчер").performScrollTo()
        compose.onNodeWithText("Служба отказалась: Не наш дом").performScrollTo()
        compose.onNodeWithTag("handover_settle_41").performScrollTo()
        compose.onAllNodesWithTag("handover_accept_41").assertCountEquals(0)
    }

    @Test fun ownRequestCanBeWithdrawnFromTheCard() {
        val brief = ApplicationHandover("h41", false, to.title, "")
        show { ApplicationHandoverBlock(application(handover = brief), handover(canWithdraw = true), setOf(HANDOVER_CAPABILITY), true, actions, { _, _ -> }) { _, _ -> } }
        compose.onNodeWithTag("handover_withdraw_41").performScrollTo().performClick()
        assertEquals(listOf("withdraw 41"), done)
        compose.onAllNodesWithTag("card_handover").assertCountEquals(0)
    }

    @Test fun serviceIsPickedFromTheList() {
        show { HandoverServiceList(listOf(from, to), false, to.id, {}) { done += it } }
        compose.onNodeWithTag("handover_service_b").assertIsSelected()
        compose.onNodeWithTag("handover_service_a").performClick()
        assertEquals(listOf("a"), done)
    }

    @Test fun rulesAndTexts() {
        val can = setOf(HANDOVER_CAPABILITY)
        assertTrue(canRequestHandover(application(), can))
        assertFalse(canRequestHandover(application(), emptySet()))
        assertFalse(canRequestHandover(application("awaiting_review"), can))
        assertFalse(canRequestHandover(application(handover = ApplicationHandover("h", false, to.title, "")), can))
        assertEquals("Просьба отправлена: Аварийная. До согласия заявка у вашей службы.", handoverRequested(handover()))
        assertEquals("В службе некому ответить. Решит диспетчер, до решения заявка у вашей службы.", handoverRequested(handover(state = "dispute", cause = "nobody")))
        assertEquals(listOf(to), handoverChoices(emptyList(), listOf(from, to), exclude = from.title))
        assertEquals(listOf(from, to), handoverChoices(listOf(from, to), listOf(to, from)))
    }
}
