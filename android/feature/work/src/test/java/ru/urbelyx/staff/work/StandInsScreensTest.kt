package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.SaverScope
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
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.IOException
import java.time.Instant
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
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
import ru.urbelyx.staff.network.DutyPerson
import ru.urbelyx.staff.network.Responsible
import ru.urbelyx.staff.network.ServiceDuty
import ru.urbelyx.staff.network.ServiceStandIns
import ru.urbelyx.staff.network.StaffMember
import ru.urbelyx.staff.network.StaffModule
import ru.urbelyx.staff.network.StandInFields
import ru.urbelyx.staff.network.StandInPower
import ru.urbelyx.staff.network.StandInRow
import ru.urbelyx.staff.network.WorkerApiException

/** Выдуманные службы и назначения. */
internal class FakeStandIns(var power: StandInPower = StandInPower.FULL) : StandInsSource {
    val asked = CopyOnWriteArrayList<String>()
    var fail: Exception? = null
    /** Эти полномочия ядро уже записало. */
    var given = emptySet<String>()
    private fun ask(what: String) { asked += what; if (what.substringBefore(' ') in setOf("create", "end", "order", "give", "endPower")) fail?.let { throw it } }
    private fun row(id: String, kind: String, state: String = "active", end: String? = "2030-01-14T19:00:00Z") =
        StandInRow(id, "s1", "p2", "Пётр Образцов", kind, state, "2029-12-31T19:00:00Z", end, "Приказ 7", null, null, false)

    override fun services(): List<ServiceDuty> { ask("services"); return listOf(
        ServiceDuty("s1", "ЖЭУ-1", Responsible(listOf(DutyPerson("p9", "Иван Начальник", false, "sick", false)), listOf(DutyPerson("p2", "Пётр Образцов", true, null, true)), listOf(DutyPerson("p2", "Пётр Образцов", true, null, false))), power),
        ServiceDuty("s2", "ЖЭУ-2", Responsible(emptyList(), emptyList(), emptyList()), power),
    ) }
    override fun card(serviceId: String): ServiceStandIns { ask("card $serviceId"); return ServiceStandIns(
        listOf(row("r1", "deputy"), row("r2", "acceptance", end = null), row("r3", "deputy", "ended")), listOf("p2" to "Пётр Образцов", "p3" to "Анна Примерова"),
        people = if (power == StandInPower.LOOK) emptyList() else people(),
    ) }
    override fun create(serviceId: String, fields: StandInFields) = ask("create $serviceId $fields")
    override fun end(serviceId: String, id: String, reason: String) = ask("end $id $reason")
    override fun setOrder(serviceId: String, personIds: List<String>, reason: String) = ask("order $personIds $reason")
    override fun powers(): List<StandInRow> { ask("powers"); return listOf(row("d1", "outage_register", end = null)) }
    override fun people() = listOf(StaffMember("p1", "Я Сам", mapOf("s1" to "master"), true), StaffMember("p2", "Пётр Образцов", mapOf("s1" to "worker"), false),
        StaffMember("p3", "Анна Примерова", mapOf("s1" to "master"), false), StaffMember("p9", "Иван Начальник", mapOf("s1" to "chief"), false))
    override fun givePower(fields: StandInFields, serviceId: String?, toDeputy: Boolean) {
        ask("give ${fields.kind} $serviceId $toDeputy")
        if (fields.kind in given) throw WorkerApiException(409, "Такое назначение на этот срок уже есть", "already_assigned")
    }
    override fun endPower(id: String, reason: String) = ask("endPower $id $reason")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class StandInsScreensTest {
    @get:Rule val compose = createComposeRule()
    private val source = FakeStandIns()
    private val panel = PanelState().apply { open("1", "standins") }
    private val clock = StaffLanguage.clock
    private val zone = TimeZone.getDefault()

    @Before fun fixedTime() { StaffLanguage.clock = { Instant.parse("2030-01-02T07:00:00Z") }; TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg")) }
    @After fun realTime() { StaffLanguage.clock = clock; TimeZone.setDefault(zone) }

    /** Проверка идёт на главном потоке: ответ «сервера» дойдёт до экрана, только если между проверками этот поток освобождать. */
    private fun until(done: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); done() }
    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun ready(tag: String) = until { count(tag) > 0 }
    private fun press(tag: String) = compose.onNodeWithTag(tag).performClick()

    private fun show(dark: Boolean = false, fontScale: Float = 1f) = compose.setContent {
        val rights = if (source.power == StandInPower.FULL) setOf("standins.read", "standins.all") else setOf("standins.read")
        val modules = listOf(StaffModule("standins", 1, rights, title = "Замещения", icon = "people", order = 44, screen = "panel"))
        // Вопрос рядом с карточкой, без окна: с полем ввода окно под Robolectric не успокаивается. Само окно проверяется на эмуляторе.
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalQuestionWindow provides { q -> Column { q.title(); Box(Modifier.height(300.dp)) { q.text() }; q.confirm(); q.dismiss() } }) {
            StaffUiTheme(dark = dark) {
                Column(Modifier.fillMaxSize().background(staffPalette.canvas)) {
                    PanelTopBar(panel, modules, "Иван Примеров", HeaderNetwork(false, false, 0, 0), {}, {})
                    PanelScreen(panel, modules, FakeResidents(), FakeOutages(), FakeJournal(), source, FakeAway(), null, {}, { throw AssertionError(it) })
                }
            }
        }
    }

    private fun shot(name: String, tag: String, dark: Boolean = false, fontScale: Float = 1f, before: () -> Unit = {}) {
        before(); show(dark, fontScale); ready(tag); until { count("panel_loading") == 0 }
        compose.onRoot().captureRoboImage("src/test/screenshots/standins/$name.png", roborazziOptions = screenshotOptions)
    }

    @Test fun list() = shot("list", "standins_s1")
    @Test fun listDark() = shot("list_dark", "standins_s1", dark = true)
    @Test fun listFont130() = shot("list_font130", "standins_s1", fontScale = 1.3f)
    @Test fun listFont200() = shot("list_font200", "standins_s1", fontScale = 2f)

    private val openService = { panel.show(PanelCard(PanelPage.STAND_IN, "s1")) }
    @Test fun service() = shot("service", "standin_new", before = openService)
    @Test fun serviceDark() = shot("service_dark", "standin_new", dark = true, before = openService)
    @Test fun serviceFont130() = shot("service_font130", "standin_new", fontScale = 1.3f, before = openService)
    @Test fun serviceFont200() = shot("service_font200", "standin_new", fontScale = 2f, before = openService)

    private val openForm = { openService(); panel.show(PanelCard(PanelPage.STAND_IN_FORM, "s1")) }
    @Test fun form() = shot("form", "standin_send", before = openForm)
    @Test fun formDark() = shot("form_dark", "standin_send", dark = true, before = openForm)
    @Test fun formFont130() = shot("form_font130", "standin_send", fontScale = 1.3f, before = openForm)
    @Test fun formFont200() = shot("form_font200", "standin_send", fontScale = 2f, before = openForm)

    private val openOrder = { openService(); panel.standIns.startOrder("s1", listOf("p2", "p3")); panel.show(PanelCard(PanelPage.STAND_IN_ORDER, "s1")) }
    @Test fun order() = shot("order", "order_p2", before = openOrder)
    @Test fun orderDark() = shot("order_dark", "order_p2", dark = true, before = openOrder)
    @Test fun orderFont130() = shot("order_font130", "order_p2", fontScale = 1.3f, before = openOrder)
    @Test fun orderFont200() = shot("order_font200", "order_p2", fontScale = 2f, before = openOrder)

    private val openPowers = { panel.standIns.tab = StandInsTab.POWERS }
    @Test fun powers() = shot("powers", "standin_row_d1", before = openPowers)
    @Test fun powersDark() = shot("powers_dark", "standin_row_d1", dark = true, before = openPowers)
    @Test fun powersFont130() = shot("powers_font130", "standin_row_d1", fontScale = 1.3f, before = openPowers)
    @Test fun powersFont200() = shot("powers_font200", "standin_row_d1", fontScale = 2f, before = openPowers)

    private val openPower = { openPowers(); panel.show(PanelCard(PanelPage.POWER_FORM, StandInDraft.POWER)) }
    @Test fun power() = shot("power", "power_send", before = openPower)
    @Test fun powerDark() = shot("power_dark", "power_send", dark = true, before = openPower)
    @Test fun powerFont130() = shot("power_font130", "power_send", fontScale = 1.3f, before = openPower)
    @Test fun powerFont200() = shot("power_font200", "power_send", fontScale = 2f, before = openPower)

    @Test fun deputyIsAppointedAndTheCardIsReadAgain() {
        openForm(); show(); ready("standin_send")
        compose.onNodeWithTag("standin_send").assertIsNotEnabled()
        press("pick_person"); ready("person_p2")
        // Себя и начальника в списке нет.
        assertEquals(0, count("person_p1") + count("person_p9"))
        press("person_p2")
        compose.onNodeWithTag("standin_reason").performScrollTo().performTextInput("Приказ 8")
        compose.onNodeWithTag("standin_send").assertIsEnabled(); press("standin_send")
        until { panel.card == PanelCard(PanelPage.STAND_IN, "s1") }
        assertTrue(source.asked.contains("create s1 ${StandInFields("p2", "deputy", null, null, "Приказ 8")}"))
        ready("standins_notice"); until { source.asked.count { it == "card s1" } >= 2 }
    }

    @Test fun lostAnswerKeepsWhatWasTyped() {
        openForm(); panel.standIns.edit("s1") { copy(person = "p2", reason = "Приказ 8") }
        source.fail = IOException(); show(); ready("standin_send"); press("standin_send"); ready("outage_error")
        assertEquals("Приказ 8", panel.standIns.draft("s1").reason); assertEquals(PanelPage.STAND_IN_FORM, panel.card?.page)
    }

    @Test fun chiefChoosesFromTheListAndNeedsTheLastDay() {
        source.power = StandInPower.TEMPORARY; openForm()
        panel.standIns.edit("s1") { copy(person = "p3", reason = "Отпуск") }
        show(); ready("standin_send")
        assertEquals(0, count("standin_kind_deputy")); compose.onNodeWithTag("standin_send").assertIsNotEnabled()
        compose.runOnIdle { panel.standIns.edit("s1") { copy(to = "2030-01-10") } }
        compose.onNodeWithTag("standin_send").assertIsEnabled(); press("standin_send")
        until { source.asked.any { it.startsWith("create") } }
        assertTrue(source.asked.contains("create s1 ${StandInFields("p3", "deputy", null, "2030-01-10T19:00:00Z", "Отпуск")}"))
    }

    @Test fun chiefEndsOnlyTemporaryDeputy() {
        source.power = StandInPower.TEMPORARY; openService(); show(); ready("standin_new")
        assertEquals(1, count("standin_end_r1")); assertEquals(0, count("standin_end_r2") + count("standin_order"))
        compose.onNodeWithTag("standin_end_r1").performScrollTo().performClick(); ready("standin_end_yes")
        compose.onNodeWithTag("standin_end_yes").assertIsNotEnabled()
        compose.onNodeWithTag("standin_reason").performTextInput("Вышел"); compose.onNodeWithTag("standin_end_yes").performScrollTo().performClick()
        until { "end r1 Вышел" in source.asked && count("standin_end_yes") == 0 }
    }

    @Test fun lookingHasNoButtons() {
        source.power = StandInPower.LOOK; openService(); show(); ready("standin_row_r1"); compose.waitForIdle()
        assertEquals(0, count("standin_new") + count("standin_end_r1") + count("standin_order"))
    }

    @Test fun orderIsSentWhole() {
        openOrder(); show(); ready("order_p2")
        compose.onNodeWithTag("order_send").assertIsNotEnabled()
        compose.onNodeWithTag("order_up_p3").performScrollTo().performClick()
        compose.onNodeWithTag("standin_reason").performScrollTo().performTextInput("Приказ 9")
        press("order_send"); until { "order [p3, p2] Приказ 9" in source.asked }
        until { panel.card?.page == PanelPage.STAND_IN && panel.standIns.order == null }
    }

    @Test fun everyPowerIsASeparateRecord() {
        openPower(); panel.standIns.edit(StandInDraft.POWER) { copy(person = "p2", where = StandInTexts.ORG, kinds = setOf("outage_close", "outage_register"), reason = "Приказ") }
        show(); ready("power_send"); press("power_send"); until { panel.card == null }
        assertEquals(listOf("give outage_register null false", "give outage_close null false"), source.asked.filter { it.startsWith("give") })
    }

    /** Ответ на первое полномочие потерялся, а запись прошла: повтор обязан дать остальные и сказать, что уже было. */
    @Test fun repeatGivesTheRestWhenOneIsAlreadyThere() {
        source.given = setOf("outage_register")
        openPower(); panel.standIns.edit(StandInDraft.POWER) { copy(person = "p2", where = StandInTexts.ORG, kinds = setOf("outage_close", "outage_register"), reason = "Приказ") }
        show(); ready("power_send"); press("power_send"); until { panel.card == null }
        assertEquals(listOf("give outage_register null false", "give outage_close null false"), source.asked.filter { it.startsWith("give") })
        assertEquals("Уже было: регистрировать. Проверьте срок в списке.", panel.standIns.notice)
    }

    /** В вопросе сказано, где снимаем полномочие: служба и вся организация не путаются. */
    @Test fun questionSaysWhereThePowerIsTaken() {
        openPowers(); show(); ready("standin_end_d1")
        compose.onNodeWithTag("standin_end_d1").performScrollTo().performClick(); ready("standin_end_yes")
        compose.onNodeWithText("Пётр Образцов, регистрировать: ЖЭУ-1. Права снимутся сразу.").assertExists()
    }

    /** Назначение уже прекратили в панели: говорим об этом и перечитываем список, а не оставляем его «действующим». */
    @Test fun refusalBecauseSomeoneElseChangedItReloadsTheList() {
        openService(); show(); ready("standin_end_r1"); val before = source.asked.count { it == "card s1" }
        source.fail = WorkerApiException(409, "Это назначение уже закончилось", "already_ended")
        compose.onNodeWithTag("standin_end_r1").performScrollTo().performClick(); ready("standin_end_yes")
        compose.onNodeWithTag("standin_reason").performTextInput("Вышел"); compose.onNodeWithTag("standin_end_yes").performScrollTo().performClick()
        until { source.asked.count { it == "card s1" } > before }
        assertEquals("Это назначение уже закончилось", panel.standIns.error)
    }

    @Test fun draftSurvivesRecreation() {
        openForm(); panel.standIns.edit("s1") { copy(person = "p2", to = "2030-01-10", reason = "Приказ 8") }
        val again = PanelState.Saver.restore(with(PanelState.Saver) { SaverScope { true }.save(panel) }!!)!!
        assertEquals(panel.standIns.draft("s1"), again.standIns.draft("s1")); assertEquals(panel.card, again.card)
        show()
    }

    @Test fun words() {
        val row = FakeStandIns().card("s1").rows
        assertEquals("с 01.01.2030 по 14.01.2030", StandInTexts.term(row[0])); assertEquals("с 01.01.2030, бессрочно", StandInTexts.term(row[1]))
        assertEquals("Иван Начальник (больничный)", StandInTexts.names(FakeStandIns().services()[0].now!!.chiefs, "никто"))
        assertTrue(StandInDraft("s1", from = "2030-01-05", to = "2030-01-04").wrongDates)
        show(); ready("standins_nobody"); compose.onNodeWithText("Некому принимать работу: ЖЭУ-2", substring = true).assertExists()
    }
}
