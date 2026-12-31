package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.LinkRefusal
import ru.urbelyx.staff.network.OutageCan
import ru.urbelyx.staff.network.OutageExistsException
import ru.urbelyx.staff.network.OutageView
import ru.urbelyx.staff.network.WorkerApiException

/** «Отключения»: нажатия и снимки. Данные выдуманы. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class OutagesShotsTest {
    @get:Rule val compose = createComposeRule()
    private val source = FakeOutages()
    private val panel = PanelState().apply { open("1", "outages") }
    private val clock = StaffLanguage.clock
    private val zone = TimeZone.getDefault()

    @Before fun fixedTime() { StaffLanguage.clock = { Instant.parse("2030-01-02T07:00:00Z") }; TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg")) }
    @After fun realTime() { StaffLanguage.clock = clock; TimeZone.setDefault(zone) }

    /** Проверка идёт на главном потоке: ответ «сервера» дойдёт до экрана, только если между проверками этот поток освобождать. */
    private fun until(done: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); done() }

    private fun show(dark: Boolean = false, fontScale: Float = 1f, rights: Set<String> = outageRights) = compose.setContent {
        val modules = outagesModules.map { it.copy(capabilities = rights) }
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            StaffUiTheme(dark = dark) {
                Column(Modifier.fillMaxSize().background(staffPalette.canvas)) {
                    PanelTopBar(panel, modules, "Иван Примеров", HeaderNetwork(false, false, 0, 0), {}, {})
                    PanelScreen(panel, modules, FakeResidents(), source, FakeJournal(), FakeStandIns(), FakeAway(), null, {}, { throw AssertionError(it) })
                }
            }
        }
    }

    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun ready(tag: String) { compose.waitUntil(10_000) { count(tag) > 0 }; compose.waitForIdle() }
    private fun asked(what: String) = until { source.asked.any { it.startsWith(what) } }
    private fun press(tag: String) = compose.onNodeWithTag(tag).performClick()

    private fun looks(name: String, ready: String, set: () -> Unit) = listOf(
        "" to { show() }, "_dark" to { show(dark = true) }, "_font130" to { show(fontScale = 1.3f) }, "_font200" to { show(fontScale = 2f) },
    ).first { it.first == name.substringAfter('|') }.let { (suffix, open) ->
        set(); open(); ready(ready)
        compose.waitUntil(10_000) { count("panel_loading") == 0 }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/outages/${name.substringBefore('|')}$suffix.png", roborazziOptions = screenshotOptions)
    }

    @Test fun list() = looks("list|", "outage_o1") {}
    @Test fun listDark() = looks("list|_dark", "outage_o1") {}
    @Test fun listFont130() = looks("list|_font130", "outage_o1") {}
    @Test fun listFont200() = looks("list|_font200", "outage_o1") {}

    private val openCard = { panel.show(PanelCard(PanelPage.OUTAGE, "o1")) }
    @Test fun card() = looks("card|", "report_t1", openCard)
    @Test fun cardDark() = looks("card|_dark", "report_t1", openCard)
    @Test fun cardFont130() = looks("card|_font130", "report_t1", openCard)
    @Test fun cardFont200() = looks("card|_font200", "report_t1", openCard)

    private val openForm = { panel.show(PanelCard(PanelPage.OUTAGE_FORM, panel.outages.startDraft(OutageDraft.new(StaffLanguage.clock())))) }
    @Test fun form() = looks("form|", "outage_save", openForm)
    @Test fun formDark() = looks("form|_dark", "outage_save", openForm)
    @Test fun formFont130() = looks("form|_font130", "outage_save", openForm)
    @Test fun formFont200() = looks("form|_font200", "outage_save", openForm)

    private val openRestore = { openCard(); panel.outages.startAct(OutageAct("o1", OutageActKind.RESTORE, off = setOf("p1"))); panel.show(PanelCard(PanelPage.OUTAGE_ACT, "o1")) }
    @Test fun restore() = looks("restore|", "restore_p1", openRestore)
    @Test fun restoreDark() = looks("restore|_dark", "restore_p1", openRestore)
    @Test fun restoreFont130() = looks("restore|_font130", "restore_p1", openRestore)
    @Test fun restoreFont200() = looks("restore|_font200", "restore_p1", openRestore)

    @Test fun onlyLookingHasNoButtons() {
        source.current = outage(can = OutageCan()); show(rights = setOf("outages.read")); ready("outage_o1")
        assertEquals(0, count("outage_new")); assertEquals(0, count("outages_notices"))
        press("outage_o1"); ready("panel_card"); compose.waitForIdle()
        assertEquals(0, count("outage_restore")); assertEquals(0, count("reports_link"))
        assertTrue(source.asked.none { it.startsWith("reports") })
    }

    @Test fun registeringOpensTheNewRecord() {
        show(); ready("outage_new"); press("outage_new"); ready("outage_save")
        compose.onNodeWithTag("outage_save").assertIsNotEnabled()
        compose.onNodeWithTag("resource_cold_water").performScrollTo().performClick()
        compose.onNodeWithTag("place_search").performScrollTo().performTextInput("учебная 15"); ready("place_pick_h1")
        compose.onNodeWithTag("place_pick_h1").performScrollTo().performClick()
        compose.onNodeWithTag("place_entrances_h1").performScrollTo().performTextInput("1, 2")
        compose.onNodeWithTag("outage_reason").performScrollTo().performTextInput("Порыв")
        compose.onNodeWithTag("outage_save").assertIsEnabled(); press("outage_save"); asked("create")
        until { panel.card == PanelCard(PanelPage.OUTAGE, "o9") }
        assertEquals(listOf("1", "2"), source.created!!.places.single().entrances)
        assertEquals("2030-01-02T07:00:00Z", source.created!!.startAt)
        assertEquals(OutageView.PENDING, panel.outages.view); assertTrue(panel.outages.drafts.isEmpty())
    }

    @Test fun secondRecordTurnsIntoAddition() {
        val key = panel.outages.startDraft(OutageDraft.new(StaffLanguage.clock()).copy(resource = "cold_water", reason = "Порыв", places = listOf(PickedPlace("h3", "ул. Учебная, 19"))))
        panel.show(PanelCard(PanelPage.OUTAGE_FORM, key))
        source.fail = OutageExistsException("уже есть", listOf(outage("o1")))
        show(); ready("outage_save"); press("outage_save"); ready("outage_existing_o1")
        source.fail = null; press("outage_existing_o1"); ready("place_h3"); press("outage_send"); asked("add 3")
        until { panel.card == PanelCard(PanelPage.OUTAGE, "o1") }
    }

    @Test fun someoneElsesChangeIsShownInsteadOfOverwriting() {
        openCard(); show(); ready("outage_terms"); press("outage_terms"); ready("outage_send")
        compose.onNodeWithTag("outage_send").assertIsNotEnabled()
        compose.onNodeWithTag("outage_to_clear").performScrollTo().performClick()
        source.fail = WorkerApiException(409, "x", LinkRefusal.STALE); source.current = outage(version = 4).copy(reason = "Чужая причина")
        press("outage_send"); ready("outage_error")
        compose.onNodeWithText("Чужая причина").assertExists()
        source.fail = null; press("outage_send")
        // Причину человек не трогал: чужая осталась, ушёл только срок.
        asked("terms null null  "); until { panel.card?.page == PanelPage.OUTAGE }
    }

    @Test fun unmarkedReportIsNotLinkedAndRefusedOneAsksWhy() {
        source.refuse = listOf(LinkRefusal("t2", LinkRefusal.REASON_NEEDED, "Адрес не совпал с отключением."))
        openCard(); show(); ready("report_t2")
        compose.onNodeWithTag("report_check_t1").performScrollTo().performClick()
        compose.onNodeWithTag("reports_link").performScrollTo().performClick(); asked("link [t2] null"); ready("report_note")
        source.refuse = emptyList()
        compose.onNodeWithTag("report_note").performScrollTo().performTextInput("тот же стояк")
        compose.onNodeWithTag("report_note_send").performScrollTo().performClick(); asked("link [t2] тот же стояк")
    }
}
