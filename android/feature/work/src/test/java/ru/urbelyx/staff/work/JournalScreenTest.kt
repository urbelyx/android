package ru.urbelyx.staff.work

import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.JournalDetails
import ru.urbelyx.staff.network.JournalFilter
import ru.urbelyx.staff.network.JournalPage
import ru.urbelyx.staff.network.JournalRow
import ru.urbelyx.staff.network.StaffModule

/** Выдуманный журнал. */
internal class FakeJournal : JournalSource {
    val asked = java.util.concurrent.CopyOnWriteArrayList<Pair<JournalFilter, String?>>()
    private val rows = listOf(
        JournalRow("j1", "2030-01-02T06:30:00Z", "Иван Примеров", "tasks.assign", "task", "t", 41, JournalDetails()),
        JournalRow("j2", "2030-01-02T06:10:00Z", null, "tasks.escalated", "task", "t", 41, JournalDetails(level = 2)),
        JournalRow("j3", "2030-01-02T05:00:00Z", "Кадровик Пример", "absences.updated", "absence", "a", null, JournalDetails(personId = "p2", kind = "vacation", from = "2030-01-09T19:00:00Z", to = "2030-01-14T19:00:00Z")),
        JournalRow("j4", "2030-01-02T04:00:00Z", "Иван Примеров", "auth.login", "person", "p1", null, JournalDetails(client = "android")),
    )
    override fun page(filter: JournalFilter, cursor: String?): JournalPage { asked += filter to cursor; return if (cursor == null) JournalPage(rows, "c2") else JournalPage(listOf(rows[0].copy(id = "j5")), null) }
    override fun people() = listOf("p1" to "Иван Примеров", "p2" to "Пётр Образцов")
    override fun services() = listOf("s1" to "ЖЭУ-1")
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class JournalScreenTest {
    @get:Rule val compose = createComposeRule()
    private val source = FakeJournal()
    private val panel = PanelState().apply { open("1", "journal") }
    private val tasks = mutableListOf<Long>()
    private val clock = StaffLanguage.clock
    private val zone = TimeZone.getDefault()

    @Before fun fixedTime() { StaffLanguage.clock = { Instant.parse("2030-01-02T07:00:00Z") }; TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg")) }
    @After fun realTime() { StaffLanguage.clock = clock; TimeZone.setDefault(zone) }

    /** Проверка идёт на главном потоке: ответ «сервера» дойдёт до экрана, только если между проверками этот поток освобождать. */
    private fun until(done: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); done() }

    private fun show(dark: Boolean = false, fontScale: Float = 1f) {
        val modules = listOf(StaffModule("journal", 1, setOf("journal.read"), title = "Журнал", icon = "archive", order = 80, screen = "panel"))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                StaffUiTheme(dark = dark) {
                    Column(Modifier.fillMaxSize().background(staffPalette.canvas)) {
                        PanelTopBar(panel, modules, "Иван Примеров", HeaderNetwork(false, false, 0, 0), {}, {})
                        PanelScreen(panel, modules, FakeResidents(), FakeOutages(), source, FakeStandIns(), FakeAway(), null, { tasks += it }, { throw AssertionError(it) })
                    }
                }
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("journal_row_j1").fetchSemanticsNodes().isNotEmpty() && panel.journal.services.value != null }
        compose.waitForIdle()
    }
    private fun shot(name: String, dark: Boolean = false, fontScale: Float = 1f) { show(dark, fontScale); compose.onRoot().captureRoboImage("src/test/screenshots/journal/$name.png", roborazziOptions = screenshotOptions) }

    @Test fun list() = shot("list")
    @Test fun listDark() = shot("list_dark", dark = true)
    @Test fun listFont130() = shot("list_font130", fontScale = 1.3f)
    @Test fun listFont200() = shot("list_font200", fontScale = 2f)

    @Test fun numberAndSectionNarrowTheList() {
        show()
        compose.onNodeWithTag("journal_tasks").performClick()
        compose.onNodeWithTag("journal_filters").performClick()
        compose.onNodeWithTag("journal_number").performTextInput("№41")
        until { source.asked.last().first == JournalFilter(section = "tasks", taskNumber = 41) }
        compose.onNodeWithTag("journal_reset").performClick()
        until { source.asked.last().first == JournalFilter() }
    }

    @Test fun recordOpensTheTask() { show(); compose.onNodeWithTag("journal_row_j1").performClick(); assertEquals(listOf(41L), tasks) }

    @Test fun moreAsksOnlyForTheShownFilter() {
        val state = JournalState()
        val noSignOut: (Exception) -> Unit = { throw AssertionError(it) }
        runBlocking {
            state.load(source, 0, noSignOut)
            state.section = "tasks"
            state.more(source, noSignOut)
            assertEquals(1, source.asked.size)
            state.load(source, 0, noSignOut); state.more(source, noSignOut)
        }
        assertEquals(listOf(null, "tasks", "tasks"), source.asked.map { it.first.section })
        assertEquals(listOf("j1", "j2", "j3", "j4", "j5"), state.list.value!!.items.map { it.id })
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun foldedFilterTellsWhatIsChosen() {
        val state = JournalState()
        assertEquals("Отбор: кто, заявка, даты", JournalTexts.chosen(state, emptyMap()))
        state.actor = "p1"; state.number = "41"; state.from = "2030-01-02"
        assertEquals("Отбор: Иван Примеров, заявка №41, с 02.01.2030", JournalTexts.chosen(state, source.people().toMap()))
        assertEquals("Вам видны записи о заявках вашей службы и действия её сотрудников.", JournalTexts.whyEmpty(filtered = false, wholeOrg = false))
        assertEquals(null, JournalTexts.whyEmpty(filtered = false, wholeOrg = true))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun wordTaskIsNotRepeated() {
        val rows = source.page(JournalFilter(), null).items
        assertEquals("Заявка отдана, №41", JournalTexts.title(rows[0]))
        assertEquals("Не взяли вовремя, поднята, заявка №41", JournalTexts.title(rows[1]))
        assertEquals("Вошёл", JournalTexts.title(rows[3]))
    }

    @Test fun details() {
        val zone = ZoneId.of("Asia/Yekaterinburg")
        val row = source.page(JournalFilter(), null).items[2]
        assertEquals("Пётр Образцов · Отпуск · было по 09.01, стало по 14.01", JournalTexts.detail(row, source.people().toMap(), emptyMap(), zone))
        assertEquals("2030-01-01T19:00:00Z", JournalTexts.start("2030-01-02", after = false, zone))
        assertEquals("2030-01-02T19:00:00Z", JournalTexts.start("2030-01-02", after = true, zone))
    }

    @Test fun codesAreNeverShown() {
        assertEquals("Другое действие: заявки", JournalTexts.action("tasks.something_new"))
        assertEquals("Другое действие: звонки СТЭК", JournalTexts.action("integration.something_new"))
        assertEquals("Другое действие", JournalTexts.action("something.new"))
        fun detail(action: String, reason: String, until: String? = null) =
            JournalTexts.detail(JournalRow("j", "2030-01-02T06:30:00Z", null, action, "task", "t", 41, JournalDetails(reason = reason, until = until)), emptyMap(), emptyMap())
        assertEquals("ждёт материал до 05.01.2030", detail("tasks.wait", "material", "2030-01-05"))
        assertEquals("отложена", detail("tasks.wait", "brand_new"))
        assertEquals("не его работа", detail("tasks.offer_declined", "not_mine"))
        assertEquals("другая причина", detail("tasks.offer_declined", "brand_new"))
        assertEquals("нет дежурного", detail("tasks.dispatch_alerted", "no_one_on_duty"))
        assertEquals("нужен человек", detail("tasks.dispatch_alerted", "brand_new"))
        assertEquals("", detail("tasks.wait_ended", "returned"))
        assertEquals("Нет доступа в подвал", detail("tasks.return", "Нет доступа в подвал"))
    }
}
