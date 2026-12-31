package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.IOException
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
import ru.urbelyx.staff.network.HouseNow
import ru.urbelyx.staff.network.HouseNowOutage
import ru.urbelyx.staff.network.HouseNowTask
import ru.urbelyx.staff.network.HouseToday
import ru.urbelyx.staff.network.SignalDanger
import ru.urbelyx.staff.network.SignalWork
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffSignal
import ru.urbelyx.staff.network.TaskHouse
import ru.urbelyx.staff.network.WorkerApplication

/** «По этому адресу», «Кто делает», отбор «Ждут» и причина возврата в списке. Все люди и адреса выдуманы. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class HouseNowScreensTest {
    @get:Rule val compose = createComposeRule()
    private val clock = StaffLanguage.clock
    private val zone = TimeZone.getDefault()

    @Before fun fixedTime() { StaffLanguage.clock = { Instant.parse("2030-01-02T07:00:00Z") }; TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg")) }
    @After fun realTime() { StaffLanguage.clock = clock; TimeZone.setDefault(zone) }

    private fun task(number: Long, title: String, premise: String?, visible: Boolean = true, status: String = "new", name: String? = null, away: Boolean = false, emergency: Boolean = false) =
        HouseNowTask("t$number", number, visible, title, premise, null, if (visible) "ЖЭУ-1" else "Электрослужба", status, status != "new", name, away,
            "2030-01-02T05:30:00Z".takeIf { status == "in_progress" }, "2030-01-02T05:00:00Z", emergency, false)

    private inner class FakeHouse(var owner: String = "own", var complete: Boolean = true) : HouseNowSource {
        val asked = mutableListOf<String>()
        var fail = false
        override fun house(taskNumber: Long): TaskHouse? { asked += "task $taskNumber"; return if (taskNumber == 99L) null else TaskHouse("h1", "кв. 5") }
        override fun now(houseId: String): HouseNow {
            asked += houseId
            if (fail) throw IOException()
            return HouseNow(complete, owner, "УК «Пример»".takeIf { owner == "foreign" },
                listOf(HouseNowOutage("o1", "cold_water", "active", "2030-01-02T04:00:00Z", "2030-01-02T13:00:00Z", false, emptyList())),
                listOf(task(51, "Нет воды", "12"), task(41, "Своя", "5"), task(52, "Течь: стояк", "5", status = "in_progress", name = "Иван Примеров", emergency = true),
                    task(53, "Нет света", null, visible = false, status = "assigned"), task(54, "Слабый напор", "7", status = "assigned", name = "Пётр Образцов", away = true), task(55, "Засор", "9")),
                6, HouseToday(4, 3))
        }
    }

    private fun screen(dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            StaffUiTheme(dark = dark) {
                Column(Modifier.fillMaxWidth().background(staffPalette.canvas).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
            }
        }
    }

    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun ready(done: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); done() }
    private fun shot(name: String) = compose.onRoot().captureRoboImage("src/test/screenshots/house/$name.png", roborazziOptions = screenshotOptions)

    private fun block(source: FakeHouse, place: HousePlace = HousePlace(task = 41), form: Boolean = false, dark: Boolean = false, fontScale: Float = 1f, state: HouseNowState = HouseNowState(), onOpen: (Long) -> Unit = {}) {
        // Ответ кладём заранее: опрос по времени в снимках не нужен.
        val house = if (place.houseId != null) TaskHouse(place.houseId!!, null) else source.house(place.task!!)
        state.put(place, HouseNowAnswer(house, house?.let { source.now(it.houseId) }, StaffLanguage.clock()))
        screen(dark, fontScale) { HouseNowBlock(state, place, onOpen, premise = "5".takeIf { form }, inForm = form) }
        compose.waitForIdle()
    }

    @Test fun card() { block(FakeHouse()); shot("card") }
    @Test fun cardDark() { block(FakeHouse(), dark = true); shot("card_dark") }
    @Test fun cardFont130() { block(FakeHouse(), fontScale = 1.3f); shot("card_font130") }
    @Test fun cardFont200() { block(FakeHouse(), fontScale = 2f); shot("card_font200") }

    private val chosen = HousePlace(houseId = "h1")
    @Test fun form() { block(FakeHouse("foreign", false), chosen, form = true); shot("form") }
    @Test fun formDark() { block(FakeHouse("foreign", false), chosen, form = true, dark = true); shot("form_dark") }
    @Test fun formFont130() { block(FakeHouse("foreign", false), chosen, form = true, fontScale = 1.3f); shot("form_font130") }
    @Test fun formFont200() { block(FakeHouse("foreign", false), chosen, form = true, fontScale = 2f); shot("form_font200") }

    private fun signal() = StaffSignal("s", "emergency", "", "41", 41, "Запах газа", "ул. Учебная, 1", "", "accepted", "", "", "", "", "",
        confirmed = true, reports = 3, noDuty = false, unreached = false, handover = false, canAccept = false, canRelease = false, canConfirm = false, recipients = emptyList(),
        dangers = listOf(SignalDanger("a", "запах газа", listOf("подъезд 2"), listOf("1", "2")), SignalDanger("b", "искрит проводка", emptyList(), listOf("3"))),
        works = listOf(SignalWork("1", 41, "ЖЭУ-1", "in_progress", true, "Иван Примеров", false, "2030-01-02T05:30:00Z", "2030-01-02T06:10:00Z"),
            SignalWork("2", 42, "ЖЭУ-1", "assigned", true, "Пётр Образцов", true, null, null), SignalWork("3", 43, "Электрослужба", "new", false, null, false, null, null)))
    private fun crewShot(name: String, dark: Boolean = false, fontScale: Float = 1f) { screen(dark, fontScale) { SignalWorks(signal()) }; compose.waitForIdle(); shot(name) }
    @Test fun crews() = crewShot("crews")
    @Test fun crewsDark() = crewShot("crews_dark", dark = true)
    @Test fun crewsFont130() = crewShot("crews_font130", fontScale = 1.3f)
    @Test fun crewsFont200() = crewShot("crews_font200", fontScale = 2f)

    /** Своей заявки в списке нет, из той же квартиры первая; чужая не открывается. */
    @Test fun sameFlatFirstAndForeignTaskDoesNotOpen() {
        val opened = mutableListOf<Long>()
        block(FakeHouse(), onOpen = { opened += it })
        assertEquals(0, count("house_now_task_41"))
        compose.onNodeWithTag("house_now_task_52").performScrollTo().performClick()
        compose.onNodeWithTag("house_now_task_53").performScrollTo().performClick()
        assertEquals(listOf(52L), opened)
        compose.onNodeWithTag("house_now_all").performScrollTo().performClick()
        assertEquals(1, count("house_now_task_55"))
    }

    /** Адреса нет в реестре: блока нет, лишнего запроса о доме тоже. */
    @Test fun unknownAddressShowsNothing() {
        val source = FakeHouse()
        block(source, HousePlace(task = 99))
        assertEquals(0, count("house_now")); assertEquals(listOf("task 99"), source.asked)
    }

    /** Обновить не вышло: прежнее остаётся с пометкой времени; другая заявка чужих сведений не видит. */
    @Test fun failureKeepsWhatIsKnownAndAnotherTaskStartsEmpty() {
        val source = FakeHouse(); val state = HouseNowState()
        screen { KeepHouseNow(state, HousePlace(task = 41), { source }) { throw AssertionError(it) }; HouseNowBlock(state, HousePlace(task = 41), {}) }
        ready { count("house_now_task_52") == 1 }
        source.fail = true
        compose.runOnIdle { state.retry() }
        ready { count("house_now_retry") == 1 }
        assertEquals(1, count("house_now_task_52"))
        assertEquals("дом заявки второй раз не спрашиваем", 1, source.asked.count { it == "task 41" })
        assertEquals(null, state.load.value.takeIf { state.place == HousePlace(task = 42) })
    }

    /** «Ждут» появляется, только когда есть отложенные. */
    @Test fun waitingTabOnlyWhenThereIsSomething() {
        var picked = ""
        val counts = androidx.compose.runtime.mutableStateOf(mapOf("waiting" to 0))
        compose.setContent { StaffUiTheme(dark = false) {
            ForemanQueueScreen(applications = emptyList(), departments = listOf(StaffDepartment(1, "ЖЭУ-1")), selectedDepartmentId = 1, loading = false, error = null,
                onDepartmentSelected = {}, onRefresh = {}, onSelect = {}, showDispatchFilters = true, filterCounts = counts.value, onFilter = { picked = it })
        } }
        assertEquals(0, count("ads_filter_waiting"))
        compose.runOnIdle { counts.value = mapOf("waiting" to 2) }
        compose.onNodeWithTag("ads_filter_waiting").performScrollTo().performClick()
        assertEquals("waiting", picked)
    }

    @Test fun returnReasonIsShortInTheList() {
        val task = WorkerApplication(id = 1, publicNumber = "№1", status = "needs_clarification", priority = "normal", topic = "Свет", address = "", description = "",
            createdAt = "", updatedAt = "", dueAt = "", departmentName = "", departmentPhone = "", completionReportState = "", completionResult = "", completionReviewNote = "Нет фото\nнового светильника")
        assertEquals("Вернули: Нет фото нового светильника", returnNote(task))
        assertEquals("", returnNote(task.copy(completionReviewNote = " ")))
        assertEquals("", returnNote(task.copy(status = "awaiting_review")))
        val long = returnNote(task.copy(completionReviewNote = "очень длинная причина ".repeat(20)))
        assertTrue(long.length <= 100 && long.endsWith("…"))
    }
}
