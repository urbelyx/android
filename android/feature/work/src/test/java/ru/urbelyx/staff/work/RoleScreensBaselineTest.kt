package ru.urbelyx.staff.work

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.StaffColors
import ru.urbelyx.staff.design.StaffLanguage
import java.time.Instant
import java.util.TimeZone
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffCompletionReport
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffHistoryEvent
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.network.WorkerSession

/**
 * Baseline screenshots of the current role screens before the modular refactor
 * (docs/release-plan.md, stage 2). Synthetic data only. Record with
 * `./gradlew :feature:work:recordRoborazziDebug`, compare with `verifyRoborazziDebug`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class RoleScreensBaselineTest {
    @get:Rule val compose = createComposeRule()

    // «Просрочено на N дней» считается от текущей даты: без фиксированных часов эталон устаревал на следующий день.
    // Часовой пояс тоже фиксирован: эталоны сняты по времени Сибая (UTC+5), а на CI пояс UTC — и все сроки уезжали на 5 часов.
    private val realClock = StaffLanguage.clock
    private var savedZone: TimeZone? = null
    @Before fun fixClock() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg"))
        StaffLanguage.clock = { Instant.parse("2026-11-19T07:00:00Z") }
    }
    @After fun restoreClock() {
        StaffLanguage.clock = realClock
        savedZone?.let(TimeZone::setDefault)
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = StaffColors.Teal, onPrimary = Color.White, background = StaffColors.Canvas, surface = Color.White, onSurface = StaffColors.Ink)) {
                content()
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = screenshotOptions)
    }

    // A fixed due date far from today: «Сегодня» / «Завтра» would make the baselines depend on the day the test runs.
    private val FAR_DUE = "2030-06-18T12:00:00+05:00"

    private fun task(id: Long, status: String, topic: String, priority: String = "normal") = WorkerApplication(
        id = id, publicNumber = "QA-$id", topic = topic, priority = priority, status = status,
        address = "ул. Тестовая, д. ${id % 9 + 1}, кв. ${id % 40 + 1}", description = "Синтетическая заявка для снимка экрана",
        dueAt = FAR_DUE, departmentName = "ЖЭУ №1", departmentPhone = "+70000000000",
        completionReportState = "", completionResult = "", createdAt = "2026-11-16T09:00:00+05:00", updatedAt = "2026-11-16T10:00:00+05:00",
    )

    private fun foreman(id: Long, status: String, assignee: String?, report: String = "") = ForemanApplication(
        id = id, publicNumber = "QA-$id", status = status, priority = if (id % 3 == 0L) "high" else "normal", topic = "Течь в подвале",
        address = "ул. Тестовая, д. ${id % 9 + 1}", description = "Синтетическая заявка", createdAt = "2026-11-16T09:00:00+05:00",
        updatedAt = "2026-11-16T10:00:00+05:00", dueAt = FAR_DUE, departmentId = 1, departmentName = "ЖЭУ №1",
        assigneeUserId = assignee?.let { 7 }, assigneeName = assignee.orEmpty(), completionReportState = report,
    )

    private val worker = WorkerSession(token = "synthetic", login = "qa.worker", displayName = "QA Исполнитель")

    @Test fun workerTaskList() = shot("worker_task_list") {
        TaskListScreen(user = worker, tasks = listOf(task(101, "new", "Засор канализации", "high"), task(102, "in_progress", "Нет света в подъезде"), task(103, "awaiting_review", "Замена смесителя")).map { it.copy(description = "") },
            busy = false, error = null, onRefresh = {}, onSelect = {}, onLogout = {})
    }

    @Test fun workerTaskListEmptyWithError() = shot("worker_task_list_error") {
        TaskListScreen(user = worker, tasks = emptyList(), busy = false, error = "Нет связи с сервером. Изменения сохранены на телефоне.", onRefresh = {}, onSelect = {}, onLogout = {})
    }

    @Test fun workerApplicationDetail() = shot("worker_application_detail") {
        DetailScreen(details = ApplicationDetails(task(102, "in_progress", "Нет света в подъезде"), emptyList()), busy = false, error = null, notice = null,
            onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _, _ -> }, draft = null, queued = emptyList(), attachmentCount = 0,
            offline = false, onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
    }

    // Отчёт вернули на доработку: исполнитель видит, что именно исправить (Core отдаёт completionReviewNote).
    private val returnedTask get() = task(106, "in_progress", "Замена лампы в подъезде").copy(completionReportState = "returned",
        completionResult = "Сделал", completionReviewNote = "Нет фото нового светильника. Сфотографируйте и отправьте отчёт снова.")

    @Test fun workerReturnedReport() = shot("worker_returned_report") {
        DetailScreen(details = ApplicationDetails(returnedTask, emptyList()), busy = false, error = null, notice = null,
            onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _, _ -> }, draft = null, queued = emptyList(), attachmentCount = 0,
            offline = false, onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
    }

    @Test fun workerSeesWhatToFixInReturnedReport() {
        compose.setContent {
            DetailScreen(details = ApplicationDetails(returnedTask, emptyList()), busy = false, error = null, notice = null,
                onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _, _ -> }, draft = null, queued = emptyList(), attachmentCount = 0,
                offline = false, onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
        }
        compose.onNodeWithText("Что исправить").assertExists()
        compose.onNodeWithText("Нет фото нового светильника. Сфотографируйте и отправьте отчёт снова.").assertExists()
    }

    // Задача электромонтёру по реестру должников: что сделать, основание и форма результата с пломбой.
    @Test fun workerPowerCutoffJob() = shot("worker_power_cutoff") {
        val work = ru.urbelyx.staff.network.FieldWork(kind = "cutoff", action = "Отключить электроэнергию", holderName = "Иванов И.И.", debt = 15230.5, months = 5,
            powerOffSince = null, noticeDeliveredOn = "2026-10-29", noticeMethod = "заказным письмом", allowedFrom = "2026-11-18", cancelled = false,
            requiresMeterReading = true, requiresSealNumber = true, outcomes = ru.urbelyx.staff.network.FieldWork.DEFAULT_OUTCOMES, result = null)
        DetailScreen(details = ApplicationDetails(task(105, "in_progress", "Приостановление электроснабжения").copy(fieldWork = work), emptyList()), busy = false, error = null, notice = null,
            onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _, _ -> }, draft = null, queued = emptyList(), attachmentCount = 0,
            offline = false, onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
    }

    @Test fun workerTasksNewLook() = shot("worker_tasks") {
        val overdueTask = task(104, "in_progress", "Течь из стояка в ванной", "high").copy(dueAt = "2026-11-15T12:00:00+05:00")
        WorkerTasksScreen(tasks = listOf(overdueTask, task(101, "new", "Засор канализации"), task(103, "needs_clarification", "Замена смесителя")).map { it.copy(description = "") },
            staleTasks = emptyList(), unsentApplicationIds = setOf(104L), busy = false, error = null, onSelect = {})
    }

    @Test fun workerTasksEmpty() = shot("worker_tasks_empty") {
        WorkerTasksScreen(tasks = emptyList(), staleTasks = emptyList(), unsentApplicationIds = emptySet(), busy = false, error = null, onSelect = {})
    }

    @Test fun login() = shot("login") {
        LoginScreen(loading = false, error = null, totpRequired = false,
            prototypeEnabled = false, onOpenPrototype = {}, onLogin = { _, _, _ -> })
    }

    @Test fun foremanDashboard() = shot("foreman_dashboard") {
        ForemanDashboard(applications = listOf(foreman(201, "new", null), foreman(202, "in_progress", "QA Исполнитель"), foreman(203, "awaiting_review", "QA Исполнитель", "pending")).map { it.copy(description = "") },
            departmentName = "ЖЭУ №1", loading = false, error = null, onOpenQueue = {}, onSelect = {})
    }

    @Test fun foremanQueue() = shot("foreman_queue") {
        ForemanQueueScreen(applications = listOf(foreman(201, "new", null), foreman(202, "in_progress", "QA Исполнитель")).map { it.copy(description = "") },
            departments = listOf(StaffDepartment(1, "ЖЭУ №1"), StaffDepartment(2, "ЖЭУ №2")), selectedDepartmentId = 1, loading = false, error = null,
            onDepartmentSelected = {}, onRefresh = {}, onSelect = {})
    }

    @Test fun operatorQueueWithFilters() = shot("operator_queue") {
        ForemanQueueScreen(applications = listOf(foreman(201, "new", null), foreman(203, "awaiting_review", "QA Исполнитель", "pending")).map { it.copy(description = "") },
            departments = listOf(StaffDepartment(1, "ЖЭУ №1"), StaffDepartment(2, "ЖЭУ №2")), selectedDepartmentId = 1, loading = false, error = null,
            onDepartmentSelected = {}, onRefresh = {}, onSelect = {}, showDispatchFilters = true)
    }

    @Test fun foremanApplicationAssign() = shot("foreman_application_assign") {
        ForemanApplicationScreen(application = foreman(201, "new", null), canAssign = true, loading = false, error = null, notice = null,
            onAssigneePickerOpen = {}, onLoadAssignees = {}, onBack = {})
    }

    @Test fun foremanApplicationDebtMark() = shot("foreman_application_debt_mark") {
        val marked = foreman(205, "new", null).copy(address = "ул. Тестовая, д. 5, кв. 12",
            debtMark = ru.urbelyx.staff.network.StaffDebtMark(debtor = true, powerOff = true, text = "Метка СТЭК: должник (долг 3 месяца и больше), отключена электроэнергия."))
        ForemanApplicationScreen(application = marked, canAssign = true, loading = false, error = null, notice = null,
            onAssigneePickerOpen = {}, onLoadAssignees = {}, onBack = {})
    }

    // Подсказка ИИ-инженера «Да / Нет» в карточке заявки мастера (модуль `ai`).
    @Test fun foremanApplicationAiSuggestion() = shot("foreman_application_ai_suggestion") {
        val suggestion = ru.urbelyx.staff.network.AiSuggestion(id = 12, applicationId = 206, applicationNumber = "QA-206", kind = "topic_change",
            title = "Сменить тему заявки", text = "ИИ-инженер: по описанию похоже на «вода». Сменить тему «Лифт» на «Прорыв, течь, стояк, затопление»?",
            acceptLabel = "Сменить тему", rejectLabel = "Оставить как есть")
        ForemanApplicationScreen(application = foreman(206, "new", null).copy(topic = "Лифт и другое оборудование"), canAssign = true, loading = false, error = null, notice = null,
            onAssigneePickerOpen = {}, onLoadAssignees = {}, onBack = {}, aiSuggestions = listOf(suggestion))
    }

    private fun staffWorker(id: Long, name: String, state: String, label: String, assignable: Boolean, active: Int, overdue: Int = 0) = ru.urbelyx.staff.network.StaffWorker(
        id = id, name = name, phone = null, departments = listOf(ru.urbelyx.staff.network.StaffDepartment(1, "ЖЭУ №1")), state = state, statusLabel = label,
        statusUntil = null, assignable = assignable, notAssignableReason = label.takeIf { !assignable }, manualAvailability = "available",
        load = ru.urbelyx.staff.network.StaffWorkerLoad(active, active.coerceAtMost(2), overdue, 0),
        specialties = listOf(ru.urbelyx.staff.network.StaffSpecialty("plumber", "Сантехник")),
        channels = listOf(ru.urbelyx.staff.network.StaffWorkerChannel("max", "MAX", true, true, null, null), ru.urbelyx.staff.network.StaffWorkerChannel("app", "Приложение", true, true, null, null)))

    private val sampleWorkers = listOf(
        staffWorker(31, "Иванов Иван Иванович", "busy", "Занят: 3 в работе", true, 3, overdue = 1),
        staffWorker(32, "Петров Пётр Петрович", "leave", "В отпуске до 25.11", false, 0),
        staffWorker(33, "Сидоров Сидор Сидорович", "available", "Свободен", true, 0),
    )

    @Test fun moreProfile() = shot("more_profile") {
        WorkerProfileScreen(worker, localLockEnabled = false, appVersionName = "1.0.0-qa", onChangeLocalLock = {}, onReadiness = {}, onLogout = {})
    }

    @Test fun moreReadiness() = shot("more_readiness") {
        AppReadinessScreen(refreshKey = 0, onBack = {}, onOpenSetting = {})
    }

    @Test fun workersList() = shot("workers_list") {
        WorkersListScreen(workers = sampleWorkers, departments = listOf(ru.urbelyx.staff.network.StaffDepartment(1, "ЖЭУ №1"), ru.urbelyx.staff.network.StaffDepartment(2, "ЖЭУ №2")),
            selectedDepartmentId = null, loading = false, error = null, pending = emptyList(), onDepartmentSelected = {}, onSelect = {}, onDropPending = {})
    }

    @Test fun workerCard() = shot("worker_card") {
        val card = ru.urbelyx.staff.network.StaffWorkerCard(sampleWorkers[0], listOf(
            ru.urbelyx.staff.network.StaffWorkerApplication(101, "QA-101", "Течь в подвале", "in_progress", null, overdue = true, transferable = true),
            ru.urbelyx.staff.network.StaffWorkerApplication(102, "QA-102", "Замена смесителя", "awaiting_review", null, overdue = false, transferable = false)))
        WorkerCardScreen(card = card, canManage = true, peers = sampleWorkers, specialtiesCatalog = listOf(ru.urbelyx.staff.network.StaffSpecialty("plumber", "Сантехник")),
            pending = emptyList(), busy = false, error = null, notice = null, onBack = {}, onAvailability = {}, onAbsence = { _, _, _, _ -> }, onSpecialties = {},
            onTransfer = { _, _ -> }, onTestChannel = {}, onUnlinkChannel = {}, onDropPending = {})
    }

    @Test fun leaderReview() = shot("leader_review") {
        val report = StaffCompletionReport(id = 1, result = "Заменён участок трубы, течь устранена.", state = "pending", reportedAt = "2026-11-16T15:00:00+05:00",
            workerName = "QA Исполнитель", reviewedAt = null, reviewerName = null, reviewNote = null, attachments = emptyList())
        AdsReviewScreen(application = foreman(203, "awaiting_review", "QA Исполнитель", "pending"), reports = listOf(report),
            history = listOf(StaffHistoryEvent("created", "Заявка зарегистрирована", "2026-11-16T09:00:00+05:00", null)), photos = emptyMap(),
            pending = null, canReview = true, loading = false, error = null, notice = null,
            onOpenPhoto = {}, onAccept = {}, onReturn = { _, _ -> }, onRetry = {}, onBack = {})
    }

    /** Работа сдана: решение по отчёту выше сигналов. Пока идёт авария — наоборот. */
    @Test fun reportComesBeforeSignalsUnlessEmergency() {
        val report = StaffCompletionReport(id = 1, result = "Готово", state = "pending", reportedAt = "2026-11-16T15:00:00+05:00",
            workerName = "QA Исполнитель", reviewedAt = null, reviewerName = null, reviewNote = null, attachments = emptyList())
        val alarm = androidx.compose.runtime.mutableStateOf(false)
        val app = androidx.compose.runtime.mutableStateOf(foreman(203, "awaiting_review", "QA Исполнитель", "pending"))
        compose.setContent {
            AdsReviewScreen(application = app.value, reports = listOf(report), history = emptyList(), photos = emptyMap(),
                pending = null, canReview = true, loading = false, error = "Ядро отказало".takeIf { alarm.value }, notice = null,
                onOpenPhoto = {}, onAccept = {}, onReturn = { _, _ -> }, onRetry = {}, onBack = {}, alarm = alarm.value,
                extraActions = { androidx.compose.material3.Text("Сигналы по заявке") })
        }
        fun top(node: androidx.compose.ui.test.SemanticsNodeInteraction) = node.fetchSemanticsNode().positionInRoot.y
        fun reportFirst() = top(compose.onNodeWithTag("ads_accept_1")) < top(compose.onNodeWithText("Сигналы по заявке"))
        org.junit.Assert.assertTrue(reportFirst())
        // Авария пришла в открытую карточку: сама заявка ещё с обычной срочностью.
        alarm.value = true
        compose.waitForIdle()
        org.junit.Assert.assertFalse(reportFirst())
        compose.onNodeWithTag("ads_accept_1").assertIsNotEnabled()
        compose.onNodeWithText("Ядро отказало").assertIsDisplayed()
        compose.onNodeWithText("Сначала авария: сигнал выше").assertExists()
        alarm.value = false
        compose.waitForIdle()
        org.junit.Assert.assertTrue(reportFirst())
        app.value = app.value.copy(priority = ru.urbelyx.staff.network.StaffPriority.EMERGENCY)
        compose.waitForIdle()
        org.junit.Assert.assertFalse(reportFirst())
    }

    @Test fun operatorReadOnlyReview() = shot("operator_review_readonly") {
        AdsReviewScreen(application = foreman(203, "awaiting_review", "QA Исполнитель", "pending"), reports = emptyList(), history = emptyList(),
            photos = emptyMap(), pending = null, canReview = false, loading = false, error = null, notice = null,
            onOpenPhoto = {}, onAccept = {}, onReturn = { _, _ -> }, onRetry = {}, onBack = {})
    }

    /** Мастер открывает отчёт на проверке: кнопок «Принять/Вернуть» у него нет, но должно быть видно, кто проверяет. */
    @Test fun masterSeesWhoReviewsPendingReport() {
        compose.setContent {
            AdsReviewScreen(application = foreman(203, "awaiting_review", "QA Исполнитель", "pending"), reports = emptyList(), history = emptyList(),
                photos = emptyMap(), pending = null, canReview = false, loading = false, error = null, notice = null,
                onOpenPhoto = {}, onAccept = {}, onReturn = { _, _ -> }, onRetry = {}, onBack = {}, canAssign = true)
        }
        compose.onNodeWithText("Отчёт передан руководителю ЖЭУ на проверку.").assertExists()
    }
}
