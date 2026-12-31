package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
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
import ru.urbelyx.staff.network.AwayHeld
import ru.urbelyx.staff.network.AwayPerson
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.Handout
import ru.urbelyx.staff.network.StaffModule
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.TaskWait
import ru.urbelyx.staff.network.Taker
import ru.urbelyx.staff.network.WorkerApiException

/** Выдуманные отсутствующие и их заявки. */
internal class FakeAway : AwaySource {
    val given = CopyOnWriteArrayList<String>()
    val keys = CopyOnWriteArrayList<String>()
    /** Отказ по номеру заявки. */
    val fail = mutableMapOf<Long, Exception>()
    /** Этих за человеком уже нет. */
    val gone = CopyOnWriteArrayList<Long>()
    private fun task(id: Long, topic: String, title: String, due: String, status: String = "new", priority: String = StaffPriority.NORMAL, service: Long = 1, wait: TaskWait? = null) =
        ForemanApplication(id, "№$id", status, priority, topic, "ул. Учебная, 1, кв. 5", title, "2030-01-01T07:00:00Z", "2030-01-01T07:00:00Z", due, service, "ЖЭУ-$service", 7, "Пётр Образцов", "none", version = 3, wait = wait)
    private val tasks = listOf(
        task(41, "Течь", "Течь: стояк в ванной", "2030-01-02T05:00:00Z", priority = StaffPriority.EMERGENCY),
        task(42, "Замена крана", "Замена крана", "2030-01-02T13:00:00Z", status = "in_progress"),
        task(43, "Освещение", "Освещение: нет света в подъезде", "2030-01-05T13:00:00Z", service = 2, wait = TaskWait("material", "2030-01-04")),
    )
    private fun left() = tasks.filter { it.id !in gone }

    override fun held() = listOfNotNull(
        left().takeIf { it.isNotEmpty() }?.let { AwayHeld(AwayPerson("p2", "Пётр Образцов", "sick", "2030-01-14T19:00:00Z"), it) },
        AwayHeld(AwayPerson("p3", "Анна Примерова", "offline", null), listOf(task(50, "Уборка", "Уборка", "2030-01-06T13:00:00Z"))),
    )
    override fun handout(personId: String) = Handout("Пётр Образцов", left(), mapOf(
        1L to listOf(Taker(8, "Иван Примеров", listOf("Сантехник"), true, 2, 1), Taker(9, "Олег Учебный", emptyList(), false, 0, 0)),
        2L to emptyList(),
    ))
    override fun give(task: ForemanApplication, to: Long, key: String) {
        given += "${task.id} $to"; keys += key
        fail[task.id]?.let { throw it }
        gone += task.id
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class AwayScreensTest {
    @get:Rule val compose = createComposeRule()
    private val source = FakeAway()
    private val panel = PanelState().apply { open("1", "away") }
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
        val modules = listOf(StaffModule("away", 1, setOf("away.read"), title = "Заявки отсутствующих", icon = "people", order = 38, screen = "panel"))
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            StaffUiTheme(dark = dark) {
                Column(Modifier.fillMaxSize().background(staffPalette.canvas)) {
                    PanelTopBar(panel, modules, "Иван Примеров", HeaderNetwork(false, false, 0, 0), {}, {})
                    PanelScreen(panel, modules, FakeResidents(), FakeOutages(), FakeJournal(), FakeStandIns(), source, null, {}, { throw AssertionError(it) })
                }
            }
        }
    }

    private fun shot(name: String, tag: String, dark: Boolean = false, fontScale: Float = 1f, before: () -> Unit = {}) {
        before(); show(dark, fontScale); ready(tag); until { count("panel_loading") == 0 }
        compose.onRoot().captureRoboImage("src/test/screenshots/away/$name.png", roborazziOptions = screenshotOptions)
    }

    @Test fun list() = shot("list", "away_p2")
    @Test fun listDark() = shot("list_dark", "away_p2", dark = true)
    @Test fun listFont130() = shot("list_font130", "away_p2", fontScale = 1.3f)
    @Test fun listFont200() = shot("list_font200", "away_p2", fontScale = 2f)

    private val openHandout = { panel.away.start("p2"); panel.away.pick(listOf(41), 8); panel.show(PanelCard(PanelPage.HANDOUT, "p2")) }
    @Test fun handout() = shot("handout", "handout_send", before = openHandout)
    @Test fun handoutDark() = shot("handout_dark", "handout_send", dark = true, before = openHandout)
    @Test fun handoutFont130() = shot("handout_font130", "handout_send", fontScale = 1.3f, before = openHandout)
    @Test fun handoutFont200() = shot("handout_font200", "handout_send", fontScale = 2f, before = openHandout)

    private fun note(name: String, dark: Boolean = false, fontScale: Float = 1f) {
        panel.away.held.put(source.held())
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                StaffUiTheme(dark = dark) { Column(Modifier.background(staffPalette.canvas).padding(16.dp)) { AwayNote(panel.away) {} } }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/away/$name.png", roborazziOptions = screenshotOptions)
    }
    @Test fun note() = note("note")
    @Test fun noteDark() = note("note_dark", dark = true)
    @Test fun noteFont130() = note("note_font130", fontScale = 1.3f)
    @Test fun noteFont200() = note("note_font200", fontScale = 2f)

    /** Заранее никто не отмечен; «Всё одному» не трогает заявку службы, где этот человек работать не может. */
    @Test fun allToOneLeavesOtherServicesAlone() {
        show(); ready("away_p2"); compose.onNodeWithTag("away_p2").performClick(); ready("handout_send")
        compose.onNodeWithTag("handout_send").assertIsNotEnabled()
        press("pick_handout_all"); ready("handout_all_8"); press("handout_all_8")
        assertEquals(mapOf(41L to 8L, 42L to 8L), panel.away.picks)
        until { runCatching { compose.onNodeWithTag("handout_send").assertIsEnabled() }.isSuccess }
        compose.onNodeWithTag("handout_send").performClick(); until { source.given.size == 2 && panel.away.step == null }
        assertEquals(listOf("41 8", "42 8"), source.given.toList())
        // Третью отдать некому: остаёмся здесь и видим итог.
        ready("handout_notice"); assertEquals("Передано заявок: 2.", panel.away.notice); assertEquals(PanelPage.HANDOUT, panel.card?.page)
    }

    /** Одну заявку уже изменили: остальные уходят, причина показана с номером, выбор остаётся. */
    @Test fun oneRefusalDoesNotStopTheOthers() {
        source.fail[41] = WorkerApiException(409, "Заявку уже изменили", "stale_version")
        openHandout(); panel.away.pick(listOf(42), 9); show(); ready("handout_send")
        until { runCatching { compose.onNodeWithTag("handout_send").assertIsEnabled() }.isSuccess }
        compose.onNodeWithTag("handout_send").performClick(); until { source.given.size == 2 && panel.away.step == null }
        assertEquals(listOf("№41: Заявку уже изменили"), panel.away.failed); assertEquals("Передано заявок: 1.", panel.away.notice)
        assertEquals(mapOf(41L to 8L), panel.away.picks)
    }

    /** Заявку на стороне отдали другому, остальные ушли: раздавать нечего, но отказ с номером и итог видны. */
    @Test fun refusalIsShownEvenWhenNothingIsLeft() {
        source.gone += 43; source.fail[41] = WorkerApiException(409, "Заявку уже изменили", "stale_version")
        openHandout(); panel.away.pick(listOf(42), 9); show(); ready("handout_send")
        until { runCatching { compose.onNodeWithTag("handout_send").assertIsEnabled() }.isSuccess }
        source.gone += 41
        compose.onNodeWithTag("handout_send").performClick(); ready("handout_empty")
        ready("handout_refused"); ready("handout_notice")
        assertEquals(listOf("№41: Заявку уже изменили"), panel.away.failed); assertEquals("Передано заявок: 1.", panel.away.notice)
    }

    /** Связь пропала: дальше не отправляем, а повтор идёт с тем же ключом, поэтому второй передачи не будет. */
    @Test fun lostConnectionStopsAndRepeatsWithTheSameKey() {
        source.fail[41] = IOException()
        openHandout(); panel.away.pick(listOf(42), 9); show(); ready("handout_send")
        until { runCatching { compose.onNodeWithTag("handout_send").assertIsEnabled() }.isSuccess }
        compose.onNodeWithTag("handout_send").performClick(); until { panel.away.failed.isNotEmpty() && panel.away.step == null }
        assertEquals(listOf("41 8"), source.given.toList()); assertEquals(2, panel.away.picks.size)
        source.fail.clear()
        until { runCatching { compose.onNodeWithTag("handout_send").assertIsEnabled() }.isSuccess }
        compose.onNodeWithTag("handout_send").performClick(); until { source.given.size == 3 && panel.away.step == null }
        assertEquals(source.keys[0], source.keys[1]); assertTrue(source.keys[1] != source.keys[2])
    }

    @Test fun choiceSurvivesRecreation() {
        openHandout()
        val again = PanelState.Saver.restore(with(PanelState.Saver) { SaverScope { true }.save(panel) }!!)!!
        assertEquals(mapOf(41L to 8L), again.away.picks); assertEquals(PanelCard(PanelPage.HANDOUT, "p2"), again.card)
        val task = source.handout("p2").tasks.first()
        assertEquals(panel.away.key(task, 8), again.away.key(task, 8))
        // Другой человек — другой выбор.
        again.away.start("p3"); assertTrue(again.away.picks.isEmpty())
    }

    @Test fun wordsAreLikeInThePanel() {
        val tasks = source.handout("p2").tasks
        assertEquals("3 заявки, аварийных: 1, просрочено: 1, уже начато: 1", AwayTexts.summary(tasks))
        assertEquals("На больничном по 14.01.2030", AwayTexts.why(source.held().first().person))
        assertEquals(listOf("Течь: стояк в ванной", "Замена крана", "Освещение: нет света в подъезде"), tasks.map(AwayTexts::what))
    }
}
