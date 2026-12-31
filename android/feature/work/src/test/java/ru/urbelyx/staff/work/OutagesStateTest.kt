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
import ru.urbelyx.staff.network.LinkRefusal
import ru.urbelyx.staff.network.OutageExistsException
import ru.urbelyx.staff.network.OutagePlace
import ru.urbelyx.staff.network.OutageView
import ru.urbelyx.staff.network.PlaceInput
import ru.urbelyx.staff.network.WorkerApiException
import java.io.IOException
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OutagesStateTest {
    // Состояние меняем без экрана: без этого Compose теряет уведомление, и следующие тесты экранов не дождутся покоя (см. NewTaskStateTest).
    @After fun letComposeSeeTheChanges() = shadowOf(Looper.getMainLooper()).idle()

    private val source = FakeOutages()
    private val state = OutagesState()
    private val noSignOut: (Exception) -> Unit = { throw AssertionError("вход жив", it) }

    @Test fun refreshKeepsThePagesAlreadyShown() = runBlocking {
        state.load(source, 0, noSignOut); state.more(source, 0, noSignOut)
        assertEquals(listOf("o1", "o2", "o3"), state.list.value!!.result.items.map { it.id })
        state.load(source, 0, noSignOut, quiet = true)
        assertEquals(3, state.list.value!!.result.items.size)
        state.show(OutageView.PENDING); state.load(source, 0, noSignOut)
        assertEquals(2, state.list.value!!.result.items.size)
    }

    @Test fun staleRecordIsReadAgainAndSaid() = runBlocking {
        var read = false
        val done = state.send(noSignOut, { "Готово" }, onStale = { read = true }) { throw WorkerApiException(409, "x", LinkRefusal.STALE) }
        assertNull(done); assertTrue(read); assertEquals(OUTAGE_STALE, state.error); assertFalse(state.busy)
    }

    @Test fun existingRecordIsOffered() = runBlocking {
        state.send(noSignOut, { "" }) { throw OutageExistsException("уже есть", listOf(outage("o7"))) }
        assertEquals("o7", state.existing.single().id); assertNotNull(state.error)
    }

    @Test fun lostConnectionKeepsTheKeyOfRepair() = runBlocking {
        val report = source.reports("o1").first()
        source.fail = IOException(); assertFalse(state.repair(source, report, noSignOut))
        source.fail = null; assertTrue(state.repair(source, report, noSignOut)); assertTrue(state.repair(source, report, noSignOut))
        val keys = source.asked.filter { it.startsWith("repair") }
        assertEquals(keys[0], keys[1]); assertTrue(keys[1] != keys[2])
    }

    @Test fun refusedReportsAreCountedApart() = runBlocking {
        source.refuse = listOf(LinkRefusal("t2", LinkRefusal.REASON_NEEDED, "Адрес не совпал"))
        state.link(source, "o1", source.reports("o1"), null, noSignOut)
        assertEquals("Связано с отключением: 1 обращение.", state.notice)
        assertEquals(5, state.refusals["t2"]!!.second)
        source.refuse = emptyList()
        state.link(source, "o1", source.reports("o1").drop(1), "соседний стояк", noSignOut)
        assertTrue(state.refusals.isEmpty())
    }

    @Test fun restoreEverywhereOnlyWhenEverythingIsMarkedAndConfirmed() {
        val act = OutageAct("o1", OutageActKind.RESTORE)
        assertNull(restoredPlaces(outage(), act))
        assertEquals(listOf(PlaceInput("h2", listOf("2"))), restoredPlaces(outage(), act.copy(off = setOf("p1"))))
        assertEquals(listOf(PlaceInput("h2", listOf("2")), PlaceInput("h1", listOf("1", "3"))),
            restoredPlaces(outage(), act.copy(off = setOf("p1"), places = listOf(PickedPlace("h1", "ул. Учебная, 15", "1, 3")))))
        assertEquals(emptyList<PlaceInput>(), restoredPlaces(outage(), act.copy(off = setOf("p1", "p2"))))
        // Новое неподтверждённое место: «везде» закрыло бы и его.
        val waiting = outage().let { it.copy(places = it.places + OutagePlace("p3", "h3", "ул. Учебная, 19", "house", null, false, null)) }
        assertEquals(listOf(PlaceInput("h1"), PlaceInput("h2", listOf("2"))), restoredPlaces(waiting, act))
        // Набрали подъезд, а потом снова отметили дом целиком: подъезд лишний.
        assertNull(restoredPlaces(outage(), act.copy(places = listOf(PickedPlace("h1", "", "1")))))
    }

    @Test fun typedFormSurvivesTheSystemClosingTheApp() {
        val panel = PanelState().apply { open("1", "outages") }
        val key = panel.outages.startDraft(OutageDraft.of(outage()))
        panel.outages.edit(key) { copy(reason = "Набрано", places = places + PickedPlace("h3", "ул. Учебная, 19", "1", "")) }
        panel.outages.startAct(OutageAct("o1", OutageActKind.TERMS, endAt = "", note = "ждём"))
        panel.outages.show(null)
        panel.show(PanelCard(PanelPage.OUTAGE, "o1")); panel.show(PanelCard(PanelPage.OUTAGE_FORM, key))
        val back = PanelState.Saver.restore(with(PanelState.Saver) { SaverScope { true }.save(panel) }!!)!!
        assertEquals(panel.outages.drafts, back.outages.drafts); assertEquals(panel.outages.act, back.outages.act)
        assertNull(back.outages.view); assertEquals(panel.card, back.card)
        back.clear(); assertTrue(back.outages.drafts.isEmpty()); assertNull(back.outages.act)
    }

    @Test fun draftContinuesUntilTheRecordChanges() {
        val key = state.startDraft(OutageDraft.of(outage())); state.edit(key) { copy(reason = "Моё") }
        state.startDraft(OutageDraft.of(outage())); assertEquals("Моё", state.drafts[key]!!.reason)
        state.startDraft(OutageDraft.of(outage(version = 4))); assertEquals("Порыв трубы во дворе", state.drafts[key]!!.reason)
    }

    @Test fun closingAnActionKeepsTheCardLoaded() = runBlocking {
        val panel = PanelState().apply { open("1", "outages") }
        panel.show(PanelCard(PanelPage.OUTAGE, "o1")); panel.show(PanelCard(PanelPage.OUTAGE_ACT, "o1"))
        panel.slot<Any>("outage", "o1").load(noSignOut) { source.get("o1") }
        panel.back(); assertNotNull(panel.slot<Any>("outage", "o1").value)
        panel.back(); assertNull(panel.slot<Any>("outage", "o1").value)
    }

    @Test fun words() {
        assertEquals("ул. Учебная, 15 и ещё домов: 1", OutageTexts.where(outage()))
        assertEquals("1 января, 05:00", panelMoment("2030-01-01T00:00:00Z", ZoneId.of("Asia/Yekaterinburg")).replace(" 2030", ""))
        assertEquals("Изменены сроки или причина. срок: было 1, стало не указано", OutageTexts.event(ru.urbelyx.staff.network.OutageEvent("", "terms", null, emptyList(), listOf(ru.urbelyx.staff.network.OutageChange("plannedEndAt", "1", null)), null)))
        assertEquals(listOf("21 обращение", "3 обращения", "12 обращений"), listOf(21, 3, 12).map(OutageTexts::reports))
    }
}
