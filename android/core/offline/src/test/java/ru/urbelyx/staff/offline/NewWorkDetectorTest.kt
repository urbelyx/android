package ru.urbelyx.staff.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.ForemanApplication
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
