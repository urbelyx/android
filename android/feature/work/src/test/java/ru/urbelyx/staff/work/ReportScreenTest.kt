package ru.urbelyx.staff.work

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.TaskReport
import ru.urbelyx.staff.network.TaskReportChange
import ru.urbelyx.staff.network.TaskReportEvent

/** Отчёт, дошедший после восстановления сети: что видит работник, что решает начальник. Данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ReportScreenTest {
    @get:Rule val compose = createComposeRule()
    private val realClock = StaffLanguage.clock
    private var savedZone: TimeZone? = null
    private val actions = mutableListOf<ReportAction>()

    @Before fun fixClock() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg"))
        StaffLanguage.clock = { Instant.parse("2026-11-19T07:00:00Z") }
    }
    @After fun restoreClock() { StaffLanguage.clock = realClock; savedZone?.let(TimeZone::setDefault) }

    private val changed = TaskReport(
        id = "r1", taskId = "t1", taskNumber = 412, workTypeTitle = "Замена смесителя", authorId = "worker", authorName = "Тестов Т. Т.", serviceName = "ЖЭУ-1", revision = 1,
        text = "Заменил смеситель на кухне, проверил на протечку", state = "awaiting_worker", holdReason = "content_changed",
        changes = listOf(TaskReportChange("premise", "12", "14"), TaskReportChange("description", "Течёт смеситель на кухне", "Течёт смеситель в ванной")),
        contentStamp = "s1", otherWork = "", photoIds = emptyList(), photosExpected = 0, performedAt = "2026-11-19T04:10:00Z", composedAt = "2026-11-19T04:20:00Z",
        sentAt = "2026-11-19T06:30:00Z", receivedAt = "2026-11-19T06:30:04Z", clockSkewSeconds = 0,
        timeline = listOf(TaskReportEvent("assigned", "2026-11-19T03:00:00Z", false), TaskReportEvent("performed", "2026-11-19T04:10:00Z", true),
            TaskReportEvent("content_changed", "2026-11-19T05:00:00Z", false), TaskReportEvent("received", "2026-11-19T06:30:04Z", false)),
        currentWorkStarted = false, opinion = "", opinionByName = "", decidedByName = "", decisionNote = "", allowed = setOf("confirm"),
    )
    private val review = changed.copy(state = "awaiting_review", holdReason = "reassigned", changes = emptyList(), currentWorkStarted = true, clockSkewSeconds = 900,
        allowed = setOf("accept", "reject", "opinion"))

    private fun open(report: TaskReport, userId: String, error: String? = null) = compose.setContent { StaffUiTheme { Screen(report, userId, error) } }
    @Composable private fun Screen(report: TaskReport, userId: String, error: String?) =
        ReportScreen(report, userId, busy = false, error = error, notice = null, loadPhoto = { _, _ -> ByteArray(0) }, onAction = { actions += it })

    @Test fun chiefSeesTheOrderOfEventsAndTheClockDifference() {
        open(review, "chief")
        compose.onNodeWithText("Заявка сейчас у другого исполнителя").assertExists()
        compose.onNodeWithTag("report_screen").performScrollToNode(hasText("Порядок событий"))
        compose.onNodeWithText("Работа выполнена, указал работник").assertExists()
        compose.onNodeWithText("Часы телефона расходятся с сервером на 15 мин.").assertExists()
    }

    @Test fun workerConfirmsTheSameWork() {
        open(changed, "worker")
        compose.onNodeWithText("Было: 12").assertExists()
        compose.onNodeWithText("Стало: 14").assertExists()
        compose.onNodeWithTag("report_same_work").performClick()
        assertEquals(listOf<ReportAction>(ReportAction.SameWork), actions)
    }

    /** Само окно с полем ввода здесь не открываем: под Robolectric оно не приходит в покой и роняет соседние проверки. */
    @Test fun explanationIsRequired() {
        assertFalse(isExplained(""))
        assertFalse(isExplained("  да  "))
        assertTrue(isExplained("Менял смеситель в квартире 12"))
    }

    @Test fun startedWorkOfTheNewPersonIsASeparateDecision() {
        open(review, "chief")
        compose.onNodeWithTag("report_accept").performClick()
        compose.onNodeWithTag("report_accept_confirm").assertDoesNotExist()
        compose.onNodeWithTag("report_accept_continue").performClick()
        assertEquals(listOf<ReportAction>(ReportAction.Accept("continue")), actions)
    }

    @Test fun buttonsComeOnlyFromTheServer() {
        open(review.copy(state = "uploading", photosExpected = 2, allowed = emptySet()), "chief")
        compose.onNodeWithTag("report_accept").assertDoesNotExist()
        compose.onNodeWithText("Пришло фото: 0 из 2. Принять отчёт можно, когда придут все.").assertExists()
    }

    @Test fun otherWorkNeverPromisesToCloseTheTask() {
        val other = review.copy(otherWork = "Менял кран")
        assertFalse(ReportTexts.needsCurrentWorkChoice(other))
        assertEquals("Заявка останется открытой: работник сделал другое.", ReportTexts.acceptEffect(other))
        assertTrue(ReportTexts.needsCurrentWorkChoice(review))
        assertFalse(ReportTexts.needsCurrentWorkChoice(review.copy(holdReason = "cancelled")))
    }

    private val off = review.copy(holdReason = "author_off", authorOffAt = "2026-11-19T06:00:00Z", photosExpected = 2, currentWorkStarted = false)

    @Test fun chiefSeesThatTheAuthorIsDisabledAndPhotosAreMissing() {
        open(off.copy(state = "uploading"), "chief")
        compose.onNodeWithText("Работника отключили, сама работа не сдана").assertExists()
        compose.onNodeWithText("Получено 0 из 2 фото").assertExists()
        compose.onNodeWithText("Принять отчёт можно, когда придут все", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("report_accept").assertExists()
    }

    @Test fun recheckIsShownButAssignedOnlyInThePanel() {
        open(off.copy(state = "recheck", decisionNote = "Проверить стояк", allowed = setOf("recheck")), "chief")
        compose.onNodeWithText("Повторная проверка").assertExists()
        compose.onNodeWithText("Назначена повторная проверка. Проверить стояк").assertExists()
        compose.onNodeWithTag("report_accept").assertDoesNotExist()
    }

    @Test fun unknownCodesAreShownInGeneralWords() {
        open(review.copy(state = "from_future", holdReason = "from_future", allowed = setOf("from_future")), "chief")
        compose.onNodeWithText("Отчёт сохранён").assertExists()
        assertEquals("Отчёт ждёт решения", ReportTexts.hold("from_future"))
    }

    @Test fun textsForDisabledAuthor() {
        assertEquals("Работника отключили, сама работа не сдана. Получено 0 из 2 фото", ReportTexts.line(off, own = false))
        assertEquals("", ReportTexts.received(off.copy(photosExpected = 0)))
        assertEquals("", ReportTexts.received(review.copy(photosExpected = 2)))
        assertTrue(ReportTexts.rejectHint(off).startsWith("Работника отключили"))
    }

    @Test fun performedTimeIsNeverInTheFuture() {
        val zone = ZoneId.of("Asia/Yekaterinburg")
        val now = Instant.parse("2026-11-19T07:00:00Z").toEpochMilli()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
        assertEquals(Instant.parse("2026-11-19T04:30:00Z").toEpochMilli(), performedMillis(today, 9, 30, now, zone))
        assertEquals(now, performedMillis(today, 23, 0, now, zone))
    }
}
