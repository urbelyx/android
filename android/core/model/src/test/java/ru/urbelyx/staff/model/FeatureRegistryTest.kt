package ru.urbelyx.staff.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.model.CardAction.ACCEPT_REPORT
import ru.urbelyx.staff.model.CardAction.ASSIGN
import ru.urbelyx.staff.model.CardAction.COMPLETE_WITH_REPORT
import ru.urbelyx.staff.model.CardAction.PROGRESS_NOTE
import ru.urbelyx.staff.model.CardAction.RETURN_REPORT
import ru.urbelyx.staff.model.CardAction.START_WORK
import ru.urbelyx.staff.model.Destination.MORE
import ru.urbelyx.staff.model.Destination.MY_TASKS
import ru.urbelyx.staff.model.Destination.QUEUE
import ru.urbelyx.staff.model.Destination.REVIEW
import ru.urbelyx.staff.model.Destination.WORKERS

/** Role → visible tabs and card actions, for the four pilot roles (release plan, decision of 14.11). */
class FeatureRegistryTest {
    private val registry = FeatureRegistry.Default
    private fun staff(vararg caps: String) = StaffSession.staff("qa", "QA", caps.toList())

    @Test fun worker() {
        val s = StaffSession.worker("qa.worker", "QA")
        assertEquals(listOf(MY_TASKS, MORE), registry.bottomBar(s))
        assertEquals(setOf(START_WORK, PROGRESS_NOTE, COMPLETE_WITH_REPORT), registry.cardActions(s))
    }

    @Test fun headOfDepartmentAssignsAndReviews() {
        val s = staff("queue.read", "application.read", "application.update", "application.completion_review", "application.history.read")
        assertEquals(listOf(QUEUE, REVIEW, MORE), registry.bottomBar(s))
        assertEquals(setOf(ASSIGN, ACCEPT_REPORT, RETURN_REPORT), registry.cardActions(s))
    }

    @Test fun workersTabOnlyWhenCoreSendsTheModule() {
        val caps = listOf("queue.read", "application.read", "application.update")
        assertEquals(listOf(QUEUE, MORE), registry.bottomBar(StaffSession.staff("qa", "QA", caps)))
        assertEquals(listOf(QUEUE, WORKERS, MORE), registry.bottomBar(StaffSession.staff("qa", "QA", caps, modules = listOf("workers", "ai"))))
        assertFalse(StaffSession.worker("qa.worker", "QA").copy(modules = setOf("workers")).hasModule("workers"))
    }

    @Test fun adsOperatorOnlyReadsTheQueue() {
        val s = staff("queue.read", "application.read")
        assertEquals(listOf(QUEUE, MORE), registry.bottomBar(s))
        assertTrue(registry.cardActions(s).isEmpty())
    }

    @Test fun directorReadsAllQueuesWithoutActions() {
        val s = staff("queue.read", "application.read", "application.history.read")
        assertEquals(listOf(QUEUE, MORE), registry.bottomBar(s))
        assertTrue(registry.cardActions(s).isEmpty())
    }

    @Test fun staffWithoutCapabilitiesSeesOnlyProfile() {
        val s = staff()
        assertEquals(listOf(MORE), registry.bottomBar(s))
        assertTrue(registry.cardActions(s).isEmpty())
    }

    @Test fun unknownCapabilitiesGrantNothing() {
        val s = staff("admin.everything", "queue.write", " ", "APPLICATION.UPDATE")
        assertTrue(s.capabilities.isEmpty())
        assertEquals(listOf(MORE), registry.bottomBar(s))
    }

    @Test fun assignNeedsTheQueueToo() {
        val s = staff("application.update")
        assertFalse(ASSIGN in registry.cardActions(s))
    }

    @Test fun workerAccountNeverGetsStaffCapabilities() {
        val s = StaffSession("qa.worker", "QA", AccountKind.WORKER, setOf(Capability.ASSIGN, Capability.QUEUE_READ, Capability.COMPLETION_REVIEW))
        assertEquals(listOf(MY_TASKS, MORE), registry.bottomBar(s))
        assertFalse(ASSIGN in registry.cardActions(s))
    }

    @Test(expected = IllegalArgumentException::class) fun duplicateFeatureIdsAreRejected() {
        FeatureRegistry(listOf(ProfileFeature, ProfileFeature))
    }
}
