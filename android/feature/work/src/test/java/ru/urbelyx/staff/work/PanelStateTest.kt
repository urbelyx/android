package ru.urbelyx.staff.work

import android.os.Looper
import androidx.compose.runtime.saveable.SaverScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ru.urbelyx.staff.network.LinkDecision
import ru.urbelyx.staff.network.WorkerApiException
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PanelStateTest {
    // Состояние меняем без экрана: без этого Compose теряет уведомление, и следующие тесты экранов не дождутся покоя (см. NewTaskStateTest).
    @After fun letComposeSeeTheChanges() = shadowOf(Looper.getMainLooper()).idle()

    private val source = FakeResidents()
    private val noSignOut: (Exception) -> Unit = { throw AssertionError("вход жив", it) }
    private fun opened() = PanelState().apply { open("1", "accounts") }

    @Test fun backGoesCardByCardThenLeavesTheList() {
        val panel = opened()
        panel.show(PanelCard(PanelPage.ACCOUNT, "a1")); panel.show(PanelCard(PanelPage.HOUSE, "h1"))
        assertTrue(panel.back()); assertEquals(PanelPage.ACCOUNT, panel.card?.page)
        assertTrue(panel.back()); assertFalse(panel.back())
    }

    @Test fun closedCardLeavesNothingInMemory() = runBlocking {
        val panel = opened()
        panel.show(PanelCard(PanelPage.ACCOUNT, "a1"))
        panel.slot<Any>("account", "a1").load(noSignOut) { source.account("a1") }
        assertNotNull(panel.slot<Any>("account", "a1").value)
        panel.back()
        assertNull(panel.slot<Any>("account", "a1").value)
    }

    @Test fun savedPlaceHasNoPersonalData() = runBlocking {
        val panel = opened()
        panel.residents.query = "учебная 15"
        panel.residents.search(source, 0, noSignOut)
        panel.show(PanelCard(PanelPage.ACCOUNT, "a1"))
        panel.slot<Any>("account", "a1").load(noSignOut) { source.account("a1") }
        val saved = with(PanelState.Saver) { SaverScope { true }.save(panel) }!!
        // Случайные ключи повтора убираем: «999» в них встречается само по себе и личными данными не является.
        val words = saved.replace(Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"), "")
        assertFalse(words.contains("Образцов") || words.contains("999") || words.contains("100200"))
        val restored = PanelState.Saver.restore(saved)!!
        assertTrue(restored.shownTo("1"))
        assertEquals("учебная 15", restored.residents.query)
        assertEquals(PanelCard(PanelPage.ACCOUNT, "a1"), restored.card)
        assertNull(restored.residents.accounts.value)
    }

    @Test fun anotherPersonSeesNothing() {
        val panel = opened().apply { residents.query = "учебная" }
        assertFalse(panel.shownTo("2")); assertFalse(panel.shownTo(null))
        panel.open("2", "accounts")
        assertEquals("", panel.residents.query)
    }

    @Test fun lostRightClosesTheSection() {
        val panel = opened()
        panel.keepOnly(residentsModules); assertTrue(panel.shownTo("1"))
        panel.keepOnly(emptyList()); assertFalse(panel.shownTo("1"))
    }

    @Test fun sameWordsAreAskedOnceUntilRefresh() = runBlocking {
        val state = ResidentsState().apply { query = "у" }
        state.search(source, 0, noSignOut); assertTrue(source.asked.isEmpty())
        state.query = "учебная"
        state.search(source, 0, noSignOut); state.search(source, 0, noSignOut)
        assertEquals(1, source.asked.size)
        state.search(source, 1, noSignOut)
        assertEquals(2, source.asked.size)
    }

    @Test fun nextPageIsAddedToTheShownOne() = runBlocking {
        val state = ResidentsState().apply { query = "учебная" }
        state.search(source, 0, noSignOut); state.more(source, noSignOut)
        assertEquals(listOf("a1", "a2", "a3"), state.accounts.value!!.result.items.map { it.id })
        assertEquals("accounts учебная 2", source.asked.last())
    }

    @Test fun failureKeepsWhatWasShown() = runBlocking {
        val state = ResidentsState().apply { query = "учебная" }
        state.search(source, 0, noSignOut)
        source.fail = IOException()
        state.search(source, 1, noSignOut)
        assertNotNull(state.accounts.value); assertNotNull(state.accounts.error)
        assertFalse(state.accounts.has("учебная" to 1))
    }

    @Test fun closedSignInIsReported() = runBlocking {
        source.fail = WorkerApiException(401, "Вход закрыт", "unauthorized")
        var lost: Exception? = null
        val load = Loaded<Any>()
        load.load({ lost = it }) { source.account("a1") }
        assertNotNull(lost); assertNull(load.error)
    }

    @Test fun refusedDecisionIsShownAndListReloaded() = runBlocking {
        val state = ResidentsState()
        source.fail = WorkerApiException(409, "Привязку уже решили.", "conflict")
        state.decide(source, "l1", LinkDecision.CONFIRM, 0, noSignOut)
        assertEquals("Привязку уже решили.", state.decideError)
        assertEquals(listOf("confirm l1", "links pending"), source.asked)
        assertNull(state.deciding)
    }

    @Test fun phoneIsDialledWithTheCountryCode() {
        assertEquals("+79990000000", dialNumber("8 (999) 000-00-00"))
        assertEquals("+79990000000", dialNumber("7 999 0000000"))
        assertEquals("+79990000000", dialNumber("9990000000"))
        assertEquals("30000", dialNumber("3-00-00"))
    }
}
