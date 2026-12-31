package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.SyncSheet
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.offline.PendingItem
import ru.urbelyx.staff.offline.PendingSummary
import ru.urbelyx.staff.offline.StaffCard
import ru.urbelyx.staff.offline.WorkerOutboxEntity

/** Что человек видит без связи: «Тревога не ушла», время данных, счёт фото, своя работа мастера. Данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1200dp-xxhdpi")
class WithoutConnectionTest {
    @get:Rule val compose = createComposeRule()

    private fun show(content: @Composable () -> Unit) = compose.setContent { StaffUiTheme(dark = false) { Column { content() } } }
    private fun item(kind: PendingItem.Kind, id: Long = 41, at: Long = 100, problem: String? = null) = PendingItem("op-$kind-$id-$at", id, kind, at, problem)
    private fun app(status: String = "in_progress", version: Int? = 3) =
        ForemanApplication(41, "№41", status, "normal", "Течь", "ул. Учебная, 1", "", "", "", "", 3, "ЖЭУ-1", 7, "Анна", "", version = version)
    private fun queued(kind: String, state: String, error: String? = null) = WorkerOutboxEntity("op", "p", 41, kind, "", "", null, state, 1, 0, error)

    @Test fun onlyUnsentWordsOfThisTaskRaiseTheWarning() {
        val summary = PendingSummary(listOf(item(PendingItem.Kind.WORKER_START, at = 10), item(PendingItem.Kind.ASSIGNMENT, at = 20), item(PendingItem.Kind.WORKER_PROGRESS, at = 300),
            item(PendingItem.Kind.WORKER_COMPLETION, at = 200), item(PendingItem.Kind.WORKER_COMPLETION, id = 42, at = 50), item(PendingItem.Kind.REVIEW_RETURN, at = 30, problem = "Не выполнено")))
        assertEquals(200L, wordsWaitingSince(summary, 41))
        assertNull(wordsWaitingSince(summary, 43))
    }

    @Test fun freshWordsWarnAtOnceOffline() {
        val summary = PendingSummary(listOf(item(PendingItem.Kind.WORKER_PROGRESS, at = System.currentTimeMillis())))
        var stuck: Boolean? = null
        show { stuck = rememberWordsStuck(summary, 41, offline = true) }
        compose.runOnIdle { assertEquals(true, stuck) }
    }

    @Test fun ordinarySendingDoesNotFrighten() {
        val summary = PendingSummary(listOf(item(PendingItem.Kind.WORKER_PROGRESS, at = System.currentTimeMillis() + 60_000)))
        var stuck: Boolean? = null
        compose.mainClock.autoAdvance = false
        show { stuck = rememberWordsStuck(summary, 41, offline = false) }
        assertEquals(false, stuck)
    }

    @Test fun warningSaysToCallAndHasBothPhones() {
        show { DangerByPhone(stuck = true, departmentPhone = "+70000000002") }
        compose.onNodeWithText("Тревога не ушла", substring = true).assertExists()
        compose.onNodeWithTag("dial_112").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("dial_service").assertExists()
    }

    @Test fun withoutServicePhoneOnly112() {
        show { SavedCardNotice(savedAt = 1, whole = false, stuck = false, departmentPhone = "") }
        compose.onNodeWithTag("dial_112").assertExists()
        compose.onNodeWithTag("dial_service").assertDoesNotExist()
        compose.onNodeWithText("Отчёты и история откроются со связью", substring = true).assertExists()
    }

    @Test fun timeOfDataHasADateOnlyWhenItIsNotToday() {
        val zone = ZoneId.of("Asia/Yekaterinburg")
        val now = Instant.parse("2026-12-31T10:00:00Z").toEpochMilli()
        assertEquals("14:05", dataTime(Instant.parse("2026-12-31T09:05:00Z").toEpochMilli(), now, zone))
        assertEquals("30.12, 14:05", dataTime(Instant.parse("2026-12-30T09:05:00Z").toEpochMilli(), now, zone))
    }

    @Test fun newestKnownCardIsShown() {
        val whole = StaffCard(app(version = 3), whole = true, savedAt = 1)
        val row = StaffCard(app(version = 3), savedAt = 9)
        assertEquals("та же версия: полная", whole, newestCard(null, whole, row))
        val newer = StaffCard(app(version = 4), savedAt = 2)
        assertEquals("решать по старой нельзя", newer, newestCard(whole, newer, row))
        assertNull(newestCard(null, null))
    }

    @Test fun brokenPhotoIsNotCountedAndNamedByTheButtons() {
        show { PhotoButtons(PhotoPicker({}, {}), enabled = true, ready = 1, problem = "Не открылось фото: 1.") }
        compose.onNodeWithText("Фото: 1 шт.").assertExists()
        compose.onNodeWithTag("photo_problem").assertTextContains("Не открылось фото: 1.")
    }

    @Test fun waitingOwnReportCanBeChangedAndWorkIsNotStartedTwice() {
        show { OwnWorkActions(app("new"), enabled = true, onStart = {}, onComplete = { _, _, _ -> }, local = OwnWorkLocal(queued = listOf(queued("COMPLETE", "PENDING")))) }
        compose.onNodeWithTag("own_work_start").assertDoesNotExist()
        compose.onNodeWithText("Изменить отчёт").assertExists()
    }

    @Test fun ownDraftIsReturnedToTheForm() {
        val sent = mutableListOf<String>()
        show { OwnWorkActions(app(), enabled = true, onStart = {}, onComplete = { text, _, at -> sent += "$text:$at" }, local = OwnWorkLocal(draft = "Заменил кран", draftRevision = 1)) }
        compose.onNodeWithTag("own_work_complete").performClick()
        compose.onNodeWithTag("own_work_confirm").performClick()
        assertEquals(listOf("Заменил кран:null"), sent)
    }

    @Test fun refusedOwnReportSaysWhy() {
        show { OwnWorkActions(app(), enabled = true, onStart = {}, onComplete = { _, _, _ -> }, local = OwnWorkLocal(queued = listOf(queued("COMPLETE", "BLOCKED", "Не выполнено. Нет права")))) }
        compose.onNodeWithText("Не выполнено. Нет права").assertExists()
    }

    /** Связь пропала, пока человек выбирал причину: форма не исчезает, а отложить можно и без связи. */
    @Test fun waitFormStaysWhenConnectionIsLost() {
        var offline by mutableStateOf(false)
        show { WaitActions(41, null, enabled = true, onWait = { _, _, _ -> }, onResume = {}, offline = offline) }
        compose.onNodeWithTag("wait_open").performClick()
        compose.onNodeWithTag("wait_note").assertExists()
        compose.runOnIdle { offline = true }
        compose.onNodeWithTag("wait_note").assertExists()
        compose.onNodeWithTag("wait_send").assertExists()
    }

    /** Пока решение ждёт отправки, второго поверх него не предлагаем; отказали — набранное на месте. */
    @Test fun waitingDecisionHidesTheFormButKeepsWhatWasTyped() {
        var pending by mutableStateOf(false)
        show { WaitActions(41, null, enabled = true, onWait = { _, _, _ -> }, onResume = {}, offline = true, pending = pending) }
        compose.onNodeWithTag("wait_open").performClick()
        compose.onNodeWithTag("wait_note").performTextInput("Жду кран")
        compose.runOnIdle { pending = true }
        compose.onNodeWithTag("wait_note").assertDoesNotExist()
        compose.runOnIdle { pending = false }
        compose.onNodeWithTag("wait_note").assertTextContains("Жду кран")
    }

    @Test fun cardNamesTheDecisionThatWaits() {
        assertEquals("Отложить №41 до 5 января", waitLabel("№41", "2027-01-05"))
        show { DecisionWaiting(PendingItem("w", 41, PendingItem.Kind.TASK_WAIT, 1, null, label = "Отложить №41 до 5 января")) }
        compose.onNodeWithText("Отложить №41 до 5 января. Ждёт отправки.").assertExists()
    }

    /** Телефон не подтверждён: сервер ответил, поэтому «не отвечает» было бы неправдой. */
    @Test fun queueSaysWhySignInIsClosed() {
        show { SyncSheet(offline = false, rows = emptyList(), stale = true, refusal = "Подтвердите этот телефон.", onDismiss = {}) {} }
        compose.onNodeWithText("Вход не подтверждён").assertExists()
        compose.onNodeWithText("Подтвердите этот телефон.").assertExists()
    }

    /** Давно набранную заявку человек отправляет сам, отклонённую возвращает в форму. */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun heldAndRefusedNewTasksHaveTheirOwnButtons() {
        var acted = 0
        fun row(held: Boolean, problem: String?) = syncRow(PendingItem("n", 0, PendingItem.Kind.NEW_TASK, 1, problem, removable = problem != null, label = "Новая заявка: Учебная 1", held = held), null, onAct = { acted++ })
        assertEquals(listOf("Отправить", "Исправить", null), listOf(row(true, "Ждала").action?.first, row(false, "Отказ").action?.first, row(false, null).action?.first))
        show { SyncSheet(offline = false, rows = listOf(row(true, "Ждала")), onDismiss = {}) {} }
        compose.onNodeWithText("Нужно проверить").assertExists()
        compose.onNodeWithTag("sync_send").assertIsNotEnabled()
        compose.onNodeWithTag("sync_action_0").performScrollTo().performClick()
        assertEquals(1, acted)
    }

    /** Крупный шрифт: предупреждение на экране у мастера сразу после отправки, а «Сохранено» его не заслоняет. */
    @Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi", fontScale = 2f)
    @Test fun masterSeesTheWarningWithLargeFont() {
        show { ForemanApplicationScreen(app(), loading = false, error = null, notice = "Сохранено на телефоне", canAssign = false, onAssigneePickerOpen = {}, onLoadAssignees = {}, onBack = {},
            alarmNotSent = { DangerByPhone(stuck = true, departmentPhone = "+70000000002") }) }
        compose.onNodeWithTag("alarm_not_sent").assertIsDisplayed()
        compose.onNodeWithTag("dial_112").assertIsDisplayed()
        compose.onNodeWithText("Сохранено на телефоне").assertDoesNotExist()
    }

    @Test fun chosenWorkerIsSeenBeforeItIsSent() {
        show { ForemanApplicationScreen(app(), loading = false, error = null, notice = null, canAssign = true, onAssigneePickerOpen = {}, onLoadAssignees = {}, onBack = {}, pendingAssignee = "Иван Иванов") }
        compose.onNodeWithText("Выбран: Иван Иванов, ждёт отправки").assertExists()
    }

    @Test fun startIsNotOfferedTwiceAndReplacedReportIsNotWaiting() {
        val task = WorkerApplication(41, "№41", "Течь", "normal", "new", "ул. Учебная, 1", "", "", "", "", "", "", "", "")
        show {
            DetailScreen(details = ApplicationDetails(task, emptyList()), busy = false, error = null, notice = null, onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _ -> },
                queued = listOf(queued("START", "PENDING"), queued("COMPLETE", "CANCELLED")), draft = null, attachmentCount = 0, offline = false,
                onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
        }
        compose.onNodeWithTag("worker_start").assertDoesNotExist()
        compose.onNodeWithTag("worker_submit_report").assertExists()
        compose.onNodeWithText("⏳ Отчёт", substring = true).assertDoesNotExist()
    }

    @Test fun refusedWaitIsNotCalledReport() {
        val task = WorkerApplication(41, "№41", "Течь", "normal", "in_progress", "ул. Учебная, 1", "", "", "", "", "", "", "", "")
        show {
            DetailScreen(details = ApplicationDetails(task, emptyList()), busy = false, error = null, notice = null, onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _ -> },
                queued = listOf(queued("WAIT", "CONFLICT", "Заявку изменили")), draft = null, attachmentCount = 0, offline = false,
                onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
        }
        compose.onNodeWithText("⏳ Отложить", substring = true).assertExists()
        compose.onNodeWithText("⏳ Отчёт", substring = true).assertDoesNotExist()
    }

    @Test fun signOutWarningGoesAwayWhenEverythingIsSent() {
        var left by mutableStateOf(2)
        var asked by mutableStateOf(true)
        show { SignOutWarning(asked, waiting = { left }, onStay = { asked = false }, onSignOut = {}) }
        compose.onNodeWithText("На телефоне осталось: 2", substring = true).assertExists()
        compose.runOnIdle { left = 0 }
        compose.onNodeWithText("Не всё отправлено").assertDoesNotExist()
        compose.runOnIdle { assertEquals(false, asked) }
    }
}
