package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.NetworkChip
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.TopBar
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.ResolveKind
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.StaffWorker
import ru.urbelyx.staff.network.StaffWorkerLoad
import ru.urbelyx.staff.network.WorkerApplication
import java.time.Instant
import java.util.TimeZone

/** Мелочи экранов до внутреннего теста (пункты 1.3, 1.4, 1.12): выдуманные данные, светлая и тёмная тема, шрифт 1,3 и 2,0. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class MinorFixesScreensTest {
    @get:Rule val compose = createComposeRule()
    private var savedZone: TimeZone? = null

    @Before fun fixTime() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg"))
        StaffLanguage.clock = { Instant.parse("2026-12-25T10:00:00Z") }
    }

    @After fun restoreTime() {
        StaffLanguage.clock = { Instant.now() }
        savedZone?.let(TimeZone::setDefault)
    }

    private fun shot(name: String, dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                StaffUiTheme(dark = dark) { Column(Modifier.fillMaxSize().background(staffPalette.canvas)) { content() } }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/minor/$name.png", roborazziOptions = screenshotOptions)
    }

    private fun task(id: Long, topic: String, due: String, priority: String = "normal", status: String = "new") = WorkerApplication(
        id = id, publicNumber = "№$id", topic = topic, priority = priority, status = status, address = "ул. Учебная, ${id % 9 + 1}, кв. 4",
        description = "Выдуманная заявка для снимка", dueAt = due, departmentName = "ЖЭУ-1", departmentPhone = "", completionReportState = "", completionResult = "",
        createdAt = "2026-12-25T13:00:00+05:00", updatedAt = "2026-12-25T13:00:00+05:00")

    private val gas = task(1412, "Запах газа", "2026-12-26T12:00:00+05:00", StaffPriority.EMERGENCY)

    @Composable private fun WorkerHome() {
        TopBar("Мои заявки", "Иванов И. · ЖЭУ-1", onMenu = {}) { NetworkChip(offline = true, pending = 1) }
        WorkerTasksScreen(tasks = listOf(task(1401, "Замена крана", "2026-12-24T12:00:00+05:00", status = "in_progress"), task(1405, "Засор канализации", "2026-12-25T18:00:00+05:00"), gas).map { it.copy(description = "") },
            staleTasks = emptyList(), unsentApplicationIds = setOf(1412), busy = false, error = null, onSelect = {})
    }

    @Test fun workerHome() = shot("worker_emergency") { WorkerHome() }
    @Test fun workerHomeDark() = shot("worker_emergency_dark", dark = true) { WorkerHome() }
    @Test fun workerHomeFont130() = shot("worker_emergency_font130", fontScale = 1.3f) { WorkerHome() }
    @Test fun workerHomeFont200() = shot("worker_emergency_font200", fontScale = 2f) { WorkerHome() }

    private fun staff(id: Long, topic: String, due: String, priority: String = "normal", status: String = "new", assignee: String? = null) = ForemanApplication(
        id, "№$id", status, priority, topic, "ул. Учебная, ${id % 9 + 1}", "", "2026-12-25T13:00:00+05:00", "", due, 1, "ЖЭУ-1", assignee?.let { 7 }, assignee.orEmpty(), "")

    @Composable private fun Queue() {
        TopBar("Очередь", "ЖЭУ-1 · Сидоров С.", onMenu = {}) { NetworkChip(offline = false, pending = 0) }
        ForemanQueueScreen(applications = listOf(staff(1398, "Нет отопления", "2026-12-24T12:00:00+05:00"), staff(1405, "Засор канализации", "2026-12-25T18:00:00+05:00", StaffPriority.URGENT, "in_progress", "Иванов И."),
            staff(1412, "Искрит щиток", "2026-12-26T12:00:00+05:00", StaffPriority.EMERGENCY_CONFIRMED)),
            departments = listOf(StaffDepartment(1, "ЖЭУ-1")), selectedDepartmentId = 1, loading = false, error = null, onDepartmentSelected = {}, onRefresh = {}, onSelect = {},
            showDispatchFilters = true, canAssign = true)
    }

    @Test fun queue() = shot("queue_emergency") { Queue() }
    @Test fun queueDark() = shot("queue_emergency_dark", dark = true) { Queue() }
    @Test fun queueFont130() = shot("queue_emergency_font130", fontScale = 1.3f) { Queue() }
    @Test fun queueFont200() = shot("queue_emergency_font200", fontScale = 2f) { Queue() }

    @Composable private fun Detail() {
        TopBar("№1412", "Запах газа", onBack = {}) { NetworkChip(offline = false, pending = 0) }
        DetailScreen(details = ApplicationDetails(gas, emptyList(), listOf("Запах газа (подъезд 2)")), busy = false, error = null, notice = null,
            onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _, _ -> }, draft = null, queued = emptyList(), attachmentCount = 0,
            offline = false, onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
    }

    @Test fun detail() = shot("detail_danger") { Detail() }
    @Test fun detailDark() = shot("detail_danger_dark", dark = true) { Detail() }
    @Test fun detailFont130() = shot("detail_danger_font130", fontScale = 1.3f) { Detail() }
    @Test fun detailFont200() = shot("detail_danger_font200", fontScale = 2f) { Detail() }

    @Test fun detailSaysWhoEndedTheEmergency() {
        val end = ru.urbelyx.staff.network.DangerEnd(true, listOf("газ"), "Сафин Р. Р.", "2026-12-25T10:00:00Z")
        compose.setContent { StaffUiTheme { DangerEndNote(listOf(end)) } }
        compose.onNodeWithText("Авария устранена: газ").assertExists()
        compose.onNodeWithText("Сафин Р. Р.", substring = true).assertExists()
    }

    @Composable private fun WithoutVisit() = Column(Modifier.padding(24.dp)) { WithoutVisitForm(ResolveKind.SOLVED_BY_PHONE, {}, "Объяснили, как перекрыть воду", {}) }

    @Test fun withoutVisit() = shot("without_visit") { WithoutVisit() }
    @Test fun withoutVisitDark() = shot("without_visit_dark", dark = true) { WithoutVisit() }
    @Test fun withoutVisitFont130() = shot("without_visit_font130", fontScale = 1.3f) { WithoutVisit() }
    @Test fun withoutVisitFont200() = shot("without_visit_font200", fontScale = 2f) { WithoutVisit() }

    @Test fun withoutVisitOffersTheSameChoiceAsThePanel() {
        var kind by mutableStateOf(ResolveKind.CONSULTATION)
        compose.setContent { StaffUiTheme { WithoutVisitForm(kind, { kind = it }, "", {}) } }
        compose.onNodeWithTag("resolve_consultation").assertIsSelected()
        compose.onNodeWithText("Решено по телефону").performClick()
        compose.onNodeWithTag("resolve_solved_by_phone").assertIsSelected()
        assertEquals(ResolveKind.SOLVED_BY_PHONE, kind)
    }

    private fun person(id: Long, name: String, online: Boolean = true) = StaffWorker(id = id, name = name, phone = null, departments = listOf(StaffDepartment(1, "ЖЭУ-1")),
        state = if (online) "available" else "offline", statusLabel = if (online) "На связи" else "Не на связи", statusUntil = null, assignable = online,
        notAssignableReason = if (online) null else "Не на связи", manualAvailability = null, load = StaffWorkerLoad(0, 0, 0, 0), specialties = emptyList(), channels = emptyList(), tasksHidden = true)

    @Composable private fun AdminHome() {
        TopBar("Исполнители", "Все ЖЭУ · Анна А.", onMenu = {}) { NetworkChip(offline = false, pending = 0) }
        WorkersListScreen(workers = listOf(person(1, "Иванов Иван"), person(2, "Петров Пётр", online = false)), departments = listOf(StaffDepartment(1, "ЖЭУ-1"), StaffDepartment(2, "ЖЭУ-2")),
            selectedDepartmentId = null, loading = false, error = null, pending = emptyList(), onDepartmentSelected = {}, onSelect = {}, onDropPending = {}, onlySection = true)
    }

    @Test fun adminHome() = shot("admin_home") { AdminHome() }
    @Test fun adminHomeDark() = shot("admin_home_dark", dark = true) { AdminHome() }
    @Test fun adminHomeFont130() = shot("admin_home_font130", fontScale = 1.3f) { AdminHome() }
    @Test fun adminHomeFont200() = shot("admin_home_font200", fontScale = 2f) { AdminHome() }
}
