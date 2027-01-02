package ru.urbelyx.staff.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.SignalRecipient
import ru.urbelyx.staff.network.StaffSignal
import ru.urbelyx.staff.network.WorkerApplication

class NewWorkDetectorTest {
    private fun item(key: String) = WorkItem(key, "t", "x")

    @Test fun firstCheckAfterSignInNeverRings() {
        val result = NewWorkDetector.detect(null, listOf(item("assigned:1"), item("assigned:2")))
        assertTrue(result.toNotify.isEmpty())
        assertEquals(setOf("assigned:1", "assigned:2"), result.seen)
    }

    @Test fun onlyNewItemsRingAndOnlyOnce() {
        val first = NewWorkDetector.detect(setOf("assigned:1"), listOf(item("assigned:1"), item("assigned:3")))
        assertEquals(listOf("assigned:3"), first.toNotify.map { it.key })
        val second = NewWorkDetector.detect(first.seen, listOf(item("assigned:1"), item("assigned:3")))
        assertTrue(second.toNotify.isEmpty())
    }

    @Test fun anItemThatLeftAndCameBackRingsAgain() {
        val gone = NewWorkDetector.detect(setOf("review:5"), emptyList())
        assertEquals(emptySet<String>(), gone.seen)
        assertEquals(listOf("review:5"), NewWorkDetector.detect(gone.seen, listOf(item("review:5"))).toNotify.map { it.key })
    }

    private fun signal(state: String, notifiedAt: String, sentAt: String = "") = StaffSignal("s1", "emergency", "t1", "t1", 7, "Запах газа", "ул. Учебная, 1", "ЖЭУ-1", state, notifiedAt, "",
        "", "", "", false, 1, false, false, false, true, false, true, listOf(SignalRecipient("me", "Иван", "chief", notifiedAt, sentAt)))

    @Test fun signalRingsAgainOnEveryRepeatUntilSomeoneAccepts() {
        val first = WorkItems.signals(listOf(signal("open", "2026-12-23T05:00:00Z")), "me")
        val shown = NewWorkDetector.detect(emptySet(), first)
        assertEquals(listOf("Похоже на аварию №7"), shown.toNotify.map { it.title })
        assertTrue(NewWorkDetector.detect(shown.seen, first).toNotify.isEmpty())
        val again = WorkItems.signals(listOf(signal("open", "2026-12-23T05:05:00Z")), "me")
        assertEquals(1, NewWorkDetector.detect(shown.seen, again).toNotify.size)
        assertEquals(first.single().notificationKey, again.single().notificationKey)
        assertTrue(WorkItems.signals(listOf(signal("accepted", "2026-12-23T05:05:00Z")), "me").isEmpty())
        assertTrue(WorkItems.signals(listOf(signal("open", "2026-12-23T05:05:00Z")), "other").isEmpty())
    }

    @Test fun signalReplacesThePlainNotificationAboutTheSameApplication() {
        val items = WorkItems.signals(listOf(signal("open", "2026-12-23T05:00:00Z")), "me") + item("unassigned:7") + item("unassigned:8")
        val result = NewWorkDetector.detect(emptySet(), items)
        assertEquals(listOf("signal:s1:1798002000000", "unassigned:8"), result.toNotify.map { it.key })
        assertTrue("unassigned:7" in result.seen)
    }

    /** Ключ — время вызова, а не отправки: пока Google не ответил, времени отправки в списке нет, и один вызов звонил бы дважды. */
    @Test fun deliveredSignalHasTheSameKeyAsItsPush() {
        val waiting = signal("open", "2026-12-23T05:00:00+00:00")
        val sent = signal("open", "2026-12-23T05:00:00+00:00", "2026-12-23T05:00:03.250+00:00")
        assertEquals("signal:s1:1798002000000", waiting.alertKey("me"))
        assertEquals(waiting.alertKey("me"), sent.alertKey("me"))
        assertEquals("signal:s1:1798002300000", signal("open", "2026-12-23T05:05:00Z", "2026-12-23T05:00:03.250Z").alertKey("me"))
    }

    @Test fun oneCallRingsOnceWhicheverWayItCameFirst() {
        val first = SignalCalls.claim(setOf("assigned:7", "signal:s2:50"), "signal:s1:100")!!
        assertEquals(setOf("assigned:7", "signal:s2:50", "signal:s1:100"), first)
        assertEquals(null, SignalCalls.claim(first, "signal:s1:100"))
        // Повтор ядра — новый вызов, он звонит. Задержавшийся прежний после него — уже нет.
        val again = SignalCalls.claim(first, "signal:s1:200")!!
        assertEquals(setOf("assigned:7", "signal:s2:50", "signal:s1:200"), again)
        assertEquals(null, SignalCalls.claim(again, "signal:s1:100"))
    }

    @Test fun callThatCameDuringTheRequestIsNotForgotten() {
        val asked = setOf("signal:s1:100", "assigned:7")
        assertEquals(setOf("assigned:7", "signal:s3:300"), SignalCalls.keep(asked + "signal:s3:300", asked, setOf("assigned:7")))
    }

    /** «Показывать всё» в Android печатает уведомление целиком на заблокированном экране: адреса в нём быть не должно. */
    @Test fun addressNeverGoesIntoANotification() {
        val items = WorkItems.signals(listOf(signal("open", "2026-12-23T05:00:00Z")), "me") + WorkItems.worker(listOf(worker(9).copy(address = "ул. Тайная, 5", completionReportState = "returned")))
        assertEquals(3, items.size)
        assertTrue(items.none { "ул." in it.text || "ул." in it.title || "ул." in it.lockText })
    }

    @Test fun tapOpensTheApplicationItself() {
        assertEquals(NoticeOpen("application", 7, type = "emergency", signalId = "s1"), WorkItems.signals(listOf(signal("open", "2026-12-23T05:00:00Z")), "me").single().open)
        assertEquals(NoticeOpen("application", 9), WorkItems.worker(listOf(worker(9))).single().open)
        val base = signal("open", "2026-12-23T05:00:00Z")
        assertEquals(NoticeOpen("report", 7, "t1", "report_review", "s1"), WorkItems.openSignal(base.copy(kind = "report_review")))
        // Саму заявку принимающая служба до согласия не видит: решают в списке передач.
        assertEquals("home", WorkItems.openSignal(base.copy(kind = "transfer_request")).screen)
        assertEquals("home", WorkItems.openSignal(base.copy(taskNumber = null)).screen)
    }

    @Test fun onlyFinishedSignalsLeaveTheShade() {
        assertTrue(WorkNotices.finished("s1", 10, setOf("s2"), 20))
        assertTrue(!WorkNotices.finished("s2", 10, setOf("s2"), 20))
        // Пришло, пока спрашивали: в ответе его быть не могло.
        assertTrue(!WorkNotices.finished("s3", 30, setOf("s2"), 20))
        assertTrue(!WorkNotices.finished(null, 10, emptySet(), 20))
    }

    @Test fun lostConnectionIsTriedAgainAndARefusalIsNot() {
        assertTrue(NewWorkCheckWorker.worthRetry(java.net.UnknownHostException()))
        assertTrue(NewWorkCheckWorker.worthRetry(ru.urbelyx.staff.network.WorkerApiException(503, "")))
        assertTrue(!NewWorkCheckWorker.worthRetry(ru.urbelyx.staff.network.WorkerApiException(401, "")))
    }

    @Test fun signOutIsKeptUntilTheCoreAnswers() {
        assertTrue(PendingSignOuts.settled(null))
        assertTrue(PendingSignOuts.settled(ru.urbelyx.staff.network.WorkerApiException(401, "")))
        assertTrue(!PendingSignOuts.settled(ru.urbelyx.staff.network.WorkerApiException(503, "")))
        assertTrue(!PendingSignOuts.settled(java.io.IOException()))
    }

    @Test fun onlyWorkersOwnTasksThatLeftAreClearedFromShade() {
        val before = setOf("assigned:1", "assigned:2", "returned:3", "review:5")
        assertEquals(setOf("assigned:2", "returned:3"), NewWorkDetector.gone(before, setOf("assigned:1")))
        assertEquals(emptySet<String>(), NewWorkDetector.gone(null, setOf("assigned:1")))
    }

    @Test fun duplicatesRingOnce() {
        assertEquals(1, NewWorkDetector.detect(emptySet(), listOf(item("unassigned:7"), item("unassigned:7"))).toNotify.size)
    }

    @Test fun aReturnedReportRingsAndASecondReturnRingsAgain() {
        val submitted = WorkItems.worker(listOf(worker(9).copy(completionReportState = "submitted")))
        val seen = NewWorkDetector.detect(null, submitted).seen
        val returned = WorkItems.worker(listOf(worker(9).copy(completionReportState = "returned")))
        val firstReturn = NewWorkDetector.detect(seen, returned)
        assertEquals(listOf("returned:9"), firstReturn.toNotify.map { it.key })
        assertEquals("Отчёт вернули на доработку", firstReturn.toNotify.single().lockText)
        assertTrue(NewWorkDetector.detect(firstReturn.seen, returned).toNotify.isEmpty())
        val resent = NewWorkDetector.detect(firstReturn.seen, submitted)
        assertEquals(listOf("returned:9"), NewWorkDetector.detect(resent.seen, returned).toNotify.map { it.key })
    }

    @Test fun needsClarificationStatusCountsAsReturned() {
        assertEquals(listOf("assigned:4", "returned:4"), WorkItems.worker(listOf(worker(4).copy(status = "needs_clarification"))).map { it.key })
    }

    @Test fun aiSuggestionsHaveAStableKeyAndANeutralLockLine() {
        val items = WorkItems.aiSuggestions(listOf(ru.urbelyx.staff.network.AiSuggestion(11, 5, "QA-5", "topic_change", "Сменить тему?", "Похоже на «Отопление»", "Сменить", "Оставить")))
        assertEquals("ai:11", items.single().key)
        assertEquals("Подсказка по заявке", items.single().lockText)
        assertTrue("QA-5" in items.single().title)
    }

    @Test fun urgentAndOverdueComeFirstSoTheyAreNotHiddenBehindMore() {
        val items = WorkItems.worker(listOf(
            worker(1).copy(dueAt = ""),
            worker(2).copy(dueAt = "2026-11-24T12:00:00+05:00"),
            worker(3).copy(dueAt = "2026-11-22T12:00:00+05:00"),
            worker(4).copy(priority = "high", dueAt = ""),
        ))
        assertEquals(listOf("assigned:4", "assigned:3", "assigned:2", "assigned:1"), items.map { it.key })
    }

    private fun worker(id: Long) = WorkerApplication(id = id, publicNumber = "QA-$id", topic = "Течь", priority = "normal", status = "new", address = "ул. Тестовая, 1",
        description = "", dueAt = "", departmentName = "ЖЭУ №1", departmentPhone = "", completionReportState = "", completionResult = "", createdAt = "", updatedAt = "")

    private fun staff(id: Long, status: String, assignee: Long?) = ForemanApplication(id = id, publicNumber = "QA-$id", status = status, priority = "normal",
        topic = "Засор", address = "ул. Тестовая, 2", description = "", createdAt = "", updatedAt = "", dueAt = "", departmentId = 1, departmentName = "ЖЭУ №1",
        assigneeUserId = assignee, assigneeName = if (assignee == null) "" else "QA Исполнитель", completionReportState = "")

    @Test fun anOfferRingsUnlessItsTimeIsOverAndTheChiefIsNotCalledWhileCoreLooksForAWorker() {
        val offer = ru.urbelyx.staff.network.WorkerOffer("o", "t", 5, "Течь", "ул. Тестовая, 1", "", expired = false)
        val item = WorkItems.offers(listOf(offer, offer.copy(number = 6, expired = true), offer.copy(id = "", number = 7, version = 1))).single()
        assertEquals("offer:5", item.key)
        assertEquals("Предложена заявка", item.lockText)
        assertTrue("ул." !in item.title + item.text)
        val queue = listOf(staff(1, "new", null).copy(dispatch = "offering"), staff(2, "new", null).copy(dispatch = "waiting_shift"), staff(3, "new", null))
        assertEquals(listOf("unassigned:3"), WorkItems.unassigned(queue).map { it.key })
    }

    @Test fun workItemsForEachRole() {
        assertEquals("Новая заявка QA-1", WorkItems.worker(listOf(worker(1))).single().title)
        val queue = listOf(staff(10, "new", null), staff(11, "in_progress", 7), staff(12, "awaiting_review", 7), staff(13, "closed", null))
        assertEquals(listOf("unassigned:10"), WorkItems.unassigned(queue).map { it.key })
        assertEquals(listOf("review:12"), WorkItems.reports(queue).map { it.key })
        assertEquals("Отчёт на проверку QA-12", WorkItems.reports(queue).single().title)
    }
}
