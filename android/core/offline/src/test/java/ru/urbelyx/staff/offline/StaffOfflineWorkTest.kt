package ru.urbelyx.staff.offline

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.network.ApplicationHandover
import ru.urbelyx.staff.network.DangerEnd
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.NEW_TASK_PATH
import ru.urbelyx.staff.network.NewTaskOptions
import ru.urbelyx.staff.network.SavedNewTask
import ru.urbelyx.staff.network.WorkTypeChoice
import ru.urbelyx.staff.network.StaffAssignee
import ru.urbelyx.staff.network.StaffCompletionReport
import ru.urbelyx.staff.network.StaffHistoryEvent
import ru.urbelyx.staff.network.StaffQueue
import ru.urbelyx.staff.network.StaffReportAttachment
import ru.urbelyx.staff.network.toOwnWork

/** Работа без связи у мастера, начальника и диспетчера: сохранённые карточки и своя работа. Данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class StaffOfflineWorkTest {
    private lateinit var database: OfflineDatabase
    private lateinit var repository: WorkerOfflineRepository
    private lateinit var cards: StaffListCache
    private var now = 1_000_000_000_000L
    private val key = "staff-1"
    private val server = "https://core.example.test"
    private val app = ForemanApplication(41, "№41", "in_progress", "high", "Течь", "ул. Учебная, 1", "Капает", "", "", "", 3, "ЖЭУ-1", 7, "Анна", "",
        residentPhone = "+70000000001", version = 4, departmentPhone = "+70000000002", seenContent = """{"taskId":"t-41"}""", residentAnswer = "Слесарь придёт завтра", transferReason = "Нужна замена трубы",
        handover = ApplicationHandover("h1", false, "Аварийная", ""), dangerEnds = listOf(DangerEnd(true, listOf("Запах газа"), "Пётр", "2030-01-01T01:00:00Z")))
    private val reports = listOf(StaffCompletionReport(9, "Заменил кран", "awaiting_review", "2030-01-01T01:00:00Z", "Иван", null, null, null,
        listOf(StaffReportAttachment(5, "2030-01-01T01:00:00Z", 10, 20, 30, true))))
    private val history = listOf(StaffHistoryEvent("created", "Создана", "2030-01-01T01:00:00Z", null, "звонок"))

    @Before fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, OfflineDatabase::class.java).allowMainThreadQueries().build()
        repository = WorkerOfflineRepository(context, database, EncryptedAttachmentStore(context) { SecretKeySpec(ByteArray(32) { 7 }, "AES") })
        cards = StaffListCache(database.dao()) { now }
    }

    @After fun close() = database.close()

    @Test fun openedCardIsReadBackWhole() = runBlocking {
        cards.saveCard(key, app, reports, history, mine = true)
        assertEquals(StaffCard(app, reports, history, whole = true, savedAt = now), cards.card(key, 41))
        assertNull("чужой вход", cards.card("staff-2", 41))
        cards.dropCard(key, 41)
        assertNull(cards.card(key, 41))
    }

    @Test fun residentPhoneIsKeptOnlyInOwnTasks() = runBlocking {
        cards.saveCard(key, app, reports, history, mine = false)
        assertEquals("", cards.card(key, 41)!!.application.residentPhone)
        assertFalse(database.dao().staffList(key, "card:41")!!.json.contains("+70000000001"))
    }

    @Test fun cardLivesAWeek() = runBlocking {
        cards.saveCard(key, app, reports, history, mine = true)
        now += StaffListCache.CARD_TTL_MS + 1
        assertNull(cards.card(key, 41))
        cards.saveCard(key, app.copy(id = 42), emptyList(), emptyList(), mine = true)
        assertNull("старая стёрта из базы", database.dao().staffList(key, "card:41"))
    }

    /** Заявку изменили: старые отчёты и история к новой версии не приставляются. */
    @Test fun ownTasksAreSavedFromTheListWithoutOpeningThem() = runBlocking {
        cards.saveOwnCards(key, listOf(app))
        assertFalse(cards.card(key, 41)!!.whole)
        cards.saveCard(key, app, reports, history, mine = true)
        cards.saveOwnCards(key, listOf(app))
        assertEquals(reports, cards.card(key, 41)!!.reports)
        cards.saveOwnCards(key, listOf(app.copy(version = 5)))
        assertEquals(5, cards.card(key, 41)!!.application.version)
        assertTrue(cards.card(key, 41)!!.reports.isEmpty() && !cards.card(key, 41)!!.whole)
    }

    @Test fun queueKeepsVersionAndTheTimeItWasLoaded() = runBlocking {
        cards.saveQueue(key, 3, "active", StaffQueue(listOf(app)))
        assertEquals(4, cards.queue(key, 3, "active")!!.items.single().version)
        assertEquals(now, cards.queueSavedAt(key, 3, "active"))
        assertNull(cards.queueSavedAt(key, 3, "awaiting_review"))
    }

    @Test fun signOutForgetsResidentsButNotTheUnsentReport() = runBlocking {
        val own = repository.openOwnWork(server, "anna", "Анна")
        repository.saveApplication(own, app.toOwnWork())
        repository.enqueueCompletion(own, app.toOwnWork(), "Заменил кран")
        repository.staffLists.saveCard(key, app, reports, history, mine = true)
        repository.forgetSignedOut()
        assertNull(repository.staffLists.card(key, 41))
        // Не «передана другому», а «устарела»: при следующем входе заявка снова станет своей.
        assertEquals("STALE", repository.cachedApplicationEntry(own, 41)?.assignmentState)
        assertEquals("описание жителя стёрто", "", repository.cachedApplicationEntry(own, 41)?.description)
        assertEquals(1, repository.syncableCount(own))
        assertEquals("тот же человек находит свою очередь", own, repository.openOwnWork(server, "anna", "Анна"))
    }

    @Test fun ownReportAndStaffCommandsAreInOneList() = runBlocking {
        val own = repository.openOwnWork(server, "anna", "Анна")
        repository.saveApplication(own, app.toOwnWork())
        repository.enqueueCompletion(own, app.toOwnWork(), "Заменил кран")
        repository.beginStaffAssignment(key, 42, 8)
        val command = repository.queueStaffCommand(key, "POST", "/workers/12/absence", "{}", "Отпуск: Иванов")
        val items = repository.observePendingSummary(key, own).first().items
        assertEquals(setOf(PendingItem.Kind.WORKER_COMPLETION, PendingItem.Kind.ASSIGNMENT, PendingItem.Kind.STAFF_COMMAND), items.map { it.kind }.toSet())
        assertEquals("Отпуск: Иванов", items.single { it.operationId == command.operationId }.label)
        assertFalse("ещё уйдёт сама", repository.removeRefusedStaff(key, command.operationId))
    }

    @Test fun taskDecisionsAndNewTaskAreNamedInTheQueue() = runBlocking {
        repository.queueStaffCommand(key, "POST", "/tasks/41/wait", """{"reason":"material","until":"2030-01-05"}""", "Отложить №41 до 5 января")
        repository.queueStaffCommand(key, "POST", "/tasks/42/handovers", """{"serviceId":"s","reason":"Стояк в подвале"}""", "Просьба передать №42: Аварийная")
        val task = SavedNewTask("""{"description":"Капает","address":{"text":"Учебная 1"}}""", """{"address":"Учебная 1"}""", sent = false)
        val created = repository.queueStaffCommand(key, "POST", NEW_TASK_PATH, task.encode(), "Новая заявка: Учебная 1", "op-new")
        val summary = repository.observePendingSummary(key).first()
        assertEquals(mapOf(41L to false, 42L to true, 0L to true), summary.items.associate { it.applicationId to it.saidWords })
        assertEquals(PendingItem.Kind.TASK_WAIT, summary.decisionFor(41)?.kind)
        assertEquals(PendingItem.Kind.HANDOVER_REQUEST, summary.decisionFor(42)?.kind)
        assertNull("ещё уйдёт сама", repository.takeBackNewTask(key, "op-new"))

        repository.failCommand(created, PendingSummary.NEW_TASK_HELD)
        val held = repository.observePendingSummary(key).first().items.single { it.kind == PendingItem.Kind.NEW_TASK }
        assertTrue(held.held && held.removable)
        assertEquals("Капает", held.text)
        repository.confirmNewTask("op-new")
        assertTrue(repository.confirmed("op-new"))

        repository.failCommand(created, "Дом закреплён за другим ЖЭУ")
        assertEquals(task, repository.takeBackNewTask(key, "op-new"))
        assertFalse("отметка ушла вместе с заявкой", repository.confirmed("op-new"))
    }

    @Test fun formListsAreKeptForWorkWithoutConnection() = runBlocking {
        val options = NewTaskOptions(listOf(WorkTypeChoice("w", "Течь", null, true)), listOf(HandoverService("s", "ЖЭУ-1")), everywhere = false)
        cards.saveNewTaskOptions(key, options)
        cards.saveServices(key, "handover", options.own)
        assertEquals(options, cards.newTaskOptions(key))
        assertEquals(options.own, cards.services(key, "handover"))
        repository.forgetSignedOut()
        assertNull(cards.newTaskOptions(key))
    }

    @Test fun handedOverOwnTaskIsNoLongerActive() = runBlocking {
        val own = repository.openOwnWork(server, "anna", "Анна")
        repository.ownWorkGone(own, 41)
        assertNull(repository.cachedApplicationEntry(own, 41))
        repository.saveApplication(own, app.toOwnWork())
        repository.ownWorkGone(own, 41)
        assertNotNull(repository.cachedApplicationEntry(own, 41))
        assertEquals("REVOKED", repository.cachedApplicationEntry(own, 41)?.assignmentState)
    }

    @Test fun assigneesAreKnownWithoutConnection() = runBlocking {
        val people = listOf(StaffAssignee(7, "Иванов И.", 3, true, "Свободен"), StaffAssignee(8, "Петров П.", 3, false, "", "leave", "В отпуске", "2030-01-05", false, "В отпуске до 05.01"))
        assertTrue(cards.assigneesOutdated(key, 3))
        cards.saveAssignees(key, 3, people)
        assertEquals(people, cards.assignees(key, 3))
        assertFalse(cards.assigneesOutdated(key, 3))
        assertNull("другая служба", cards.assignees(key, 4))
    }

    @Test fun refusedAssignmentDoesNotBlockANewChoice() = runBlocking {
        val refused = repository.beginStaffAssignment(key, 41, 7, seenVersion = 3)
        repository.failAssignment(refused, "Не выполнено. Заявку изменили")
        val next = repository.beginStaffAssignment(key, 41, 8, seenVersion = 5)
        assertEquals(8L, next.assigneeUserId)
        assertEquals(5, repository.seenVersion(next.operationId))
        assertNull(repository.seenVersion(refused.operationId))
    }

    @Test fun workerSignOutAlsoForgetsResidents() = runBlocking {
        val worker = repository.saveProfile(server, "ivan", "Иван")
        repository.saveApplication(worker, app.toOwnWork().copy(residentPhone = "+70000000001"))
        repository.forgetSignedOut()
        val row = repository.cachedApplicationEntry(worker, 41)!!
        assertEquals("", repository.withPhone(row).residentPhone)
        assertEquals("", row.description)
    }
}
