package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Done
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.NetworkChip
import ru.urbelyx.staff.design.ui.RoleDrawerSheet
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.SyncRow
import ru.urbelyx.staff.design.ui.SyncSheet
import ru.urbelyx.staff.design.ui.TopBar
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.model.Destination
import ru.urbelyx.staff.model.StaffSession
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.WorkerApplication
import java.time.Instant
import java.util.TimeZone

/**
 * Новый вид (утверждён владельцем 19.11.2026): шапка с меню и меткой сети, вкладки в одну строку, карточки с полосой
 * срочности, боковое меню по правам роли, шторка синхронизации. Телефон 360 dp, светлая и тёмная тема, крупный шрифт 1,3.
 * Время зафиксировано: 19.11.2026 15:00 (+05:00), поэтому «просрочено» и «сегодня» не зависят от дня запуска.
 * Запись: `./gradlew :feature:work:recordRoborazziDebug`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class RedesignScreensTest {
    @get:Rule val compose = createComposeRule()
    private var savedZone: TimeZone? = null

    @Before fun fixTime() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg"))
        StaffLanguage.clock = { Instant.parse("2026-11-19T10:00:00Z") }
    }

    @After fun restoreTime() {
        StaffLanguage.clock = { Instant.now() }
        savedZone?.let(TimeZone::setDefault)
    }

    private fun shot(name: String, dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                StaffUiTheme(dark = dark) { content() }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/redesign/$name.png", roborazziOptions = screenshotOptions)
    }

    private fun task(id: Long, topic: String, address: String, due: String, status: String = "new", report: String = "") = WorkerApplication(
        id = id, publicNumber = "$id", topic = topic, priority = "normal", status = status, address = address,
        description = "Синтетическая заявка для снимка экрана", dueAt = due, departmentName = "ЖЭУ №1", departmentPhone = "+70000000000",
        completionReportState = report, completionResult = "", createdAt = "2026-11-19T09:00:00+05:00", updatedAt = "2026-11-19T10:00:00+05:00",
    )

    private val workerTasks = listOf(
        task(1042, "Течь из стояка", "Ленина 12, кв. 41", "2026-11-19T12:30:00+05:00", status = "in_progress"),
        task(1045, "Нет света в подъезде", "Мира 8, подъезд 3", "2026-11-19T18:00:00+05:00", status = "in_progress"),
        task(1031, "Не закрыт люк", "Садовая 5, двор", "2026-11-21T12:00:00+05:00", status = "returned", report = "returned"),
        task(1039, "Засор канализации", "Ленина 14, кв. 3", "2026-11-20T12:00:00+05:00"),
        task(1028, "Замена лампы", "Мира 10, подъезд 1", "2026-11-25T12:00:00+05:00", status = "awaiting_review", report = "pending"),
    )

    private fun foreman(id: Long, topic: String, address: String, due: String, status: String, assignee: String?, department: String = "ЖЭУ №1") = ForemanApplication(
        id = id, publicNumber = "$id", status = status, priority = "normal", topic = topic, address = address, description = "Синтетическая заявка",
        createdAt = "2026-11-19T09:00:00+05:00", updatedAt = "2026-11-19T10:00:00+05:00", dueAt = due, departmentId = 1, departmentName = department,
        assigneeUserId = assignee?.let { 7 }, assigneeName = assignee.orEmpty(), completionReportState = if (status == "awaiting_review") "pending" else "",
    )

    private val queue = listOf(
        foreman(1039, "Засор канализации", "Ленина 14, кв. 3", "2026-11-20T12:00:00+05:00", "new", null),
        foreman(1036, "Нет отопления", "Мира 3, кв. 12", "2026-11-18T12:00:00+05:00", "new", null),
        foreman(1045, "Нет света в подъезде", "Мира 8, подъезд 3", "2026-11-19T18:00:00+05:00", "in_progress", "Иванов И."),
        foreman(1028, "Замена лампы", "Мира 10, подъезд 1", "2026-11-25T12:00:00+05:00", "awaiting_review", "Иванов И."),
    )
    private val departments = listOf(StaffDepartment(1, "ЖЭУ №1"))

    @Composable private fun WorkerHome(offline: Boolean = false) = Column(Modifier.fillMaxSize()) {
        TopBar("Мои заявки", "Иванов И. · ЖЭУ №1", onMenu = {}) { NetworkChip(offline = offline, pending = if (offline) 2 else 0) }
        WorkerTasksScreen(tasks = workerTasks, staleTasks = emptyList(), unsentApplicationIds = emptySet(), busy = false, error = null, onSelect = {})
    }

    @Composable private fun Queue(title: String, subtitle: String, dispatch: Boolean, filter: String = "active", canAssign: Boolean = false, canReview: Boolean = false) =
        Column(Modifier.fillMaxSize()) {
            TopBar(title, subtitle, onMenu = {}) { NetworkChip(offline = false, pending = 0) }
            ForemanQueueScreen(applications = if (filter == "awaiting_review") queue.filter { it.status == "awaiting_review" } else queue, departments = departments,
                selectedDepartmentId = 1, loading = false, error = null, onDepartmentSelected = {}, onRefresh = {}, onSelect = {},
                filter = filter, showDispatchFilters = dispatch, canAssign = canAssign, canReview = canReview)
        }

    @Composable private fun WithDrawer(session: StaffSession, selected: Destination, name: String, role: String, under: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
        under()
        Box(Modifier.fillMaxSize().background(staffPalette.scrim))
        RoleDrawerSheet(session, selected, name, role, onSelect = {}, badges = mapOf(selected to 3), pending = 2, version = "Urbelyx Про 1.2.0")
    }

    private val worker = StaffSession.worker("qa.worker", "Иванов Иван")
    private val master = StaffSession.staff("qa.master", "Сидоров Сергей", listOf("queue.read", "application.read", "application.update", "application.completion_review"), 2, listOf(1), listOf("workers"))
    private val director = StaffSession.staff("qa.director", "Алексеева Мария", listOf("queue.read", "application.read"), 3, listOf(1))

    // ---------- исполнитель ----------
    @Test fun workerHome() = shot("worker_home") { WorkerHome() }
    @Test fun workerHomeDark() = shot("worker_home_dark", dark = true) { WorkerHome() }
    @Test fun workerHomeLargeFont() = shot("worker_home_font130", fontScale = 1.3f) { WorkerHome() }
    @Test fun workerDrawer() = shot("worker_drawer") { WithDrawer(worker, Destination.MY_TASKS, "Иванов Иван", "Исполнитель") { WorkerHome() } }
    @Test fun workerDrawerDark() = shot("worker_drawer_dark", dark = true) { WithDrawer(worker, Destination.MY_TASKS, "Иванов Иван", "Исполнитель") { WorkerHome() } }

    // ---------- шторка синхронизации ----------
    private val syncRows = listOf(SyncRow(Icons.Filled.Add, "Фото к №1042", null), SyncRow(Icons.Filled.Done, "Отчёт по №1045", null))
    @Test fun syncSheet() = shot("sync_sheet") { Box(Modifier.fillMaxSize()) { WorkerHome(offline = true); SyncSheet(offline = true, rows = syncRows, onDismiss = {}, onSend = {}) } }
    @Test fun syncSheetDark() = shot("sync_sheet_dark", dark = true) { Box(Modifier.fillMaxSize()) { WorkerHome(offline = true); SyncSheet(offline = true, rows = syncRows, onDismiss = {}, onSend = {}) } }
    @Test fun syncSheetProblem() = shot("sync_sheet_problem") {
        Box(Modifier.fillMaxSize()) { WorkerHome(); SyncSheet(offline = false, rows = listOf(SyncRow(Icons.Filled.Done, "Отчёт по №1045", "Заявку уже закрыли — отчёт не нужен")), onDismiss = {}, onSend = {}) }
    }

    // ---------- мастер ----------
    @Test fun masterQueue() = shot("master_queue") { Queue("Очередь", "ЖЭУ №1 · Сидоров С.", dispatch = false, canAssign = true, canReview = true) }
    @Test fun masterQueueDark() = shot("master_queue_dark", dark = true) { Queue("Очередь", "ЖЭУ №1 · Сидоров С.", dispatch = false, canAssign = true, canReview = true) }
    @Test fun masterQueueLargeFont() = shot("master_queue_font130", fontScale = 1.3f) { Queue("Очередь", "ЖЭУ №1 · Сидоров С.", dispatch = false, canAssign = true, canReview = true) }
    @Test fun masterDrawer() = shot("master_drawer") { WithDrawer(master, Destination.QUEUE, "Сидоров Сергей", "ЖЭУ №1") { Queue("Очередь", "ЖЭУ №1 · Сидоров С.", dispatch = false, canAssign = true) } }

    // ---------- оператор АДС и руководитель: проверка, без «Назначить» ----------
    @Test fun operatorReview() = shot("operator_review") { Queue("На проверке", "АДС · Смирнова А.", dispatch = true, filter = "awaiting_review", canReview = true) }
    @Test fun operatorReviewDark() = shot("operator_review_dark", dark = true) { Queue("На проверке", "АДС · Смирнова А.", dispatch = true, filter = "awaiting_review", canReview = true) }

    // ---------- директор: только просмотр ----------
    @Test fun directorQueue() = shot("director_queue") { Queue("Очередь", "Все подразделения", dispatch = true) }
    @Test fun directorDrawerDark() = shot("director_drawer_dark", dark = true) { WithDrawer(director, Destination.QUEUE, "Алексеева Мария", "Директор") { Queue("Очередь", "Все подразделения", dispatch = true) } }

    // ---------- вход ----------
    @Test fun loginDark() = shot("login_dark", dark = true) {
        LoginScreen(loading = false, error = null, totpRequired = false, prototypeEnabled = false, onOpenPrototype = {}, onLogin = { _, _, _ -> })
    }
}
