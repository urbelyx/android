package ru.urbelyx.staff.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.urbelyx.staff.design.StaffArea

/** «Назад» ведёт на шаг вверх, а приложение сворачивает только с главного списка. */
class BackNavigationTest {
    private fun step(
        signedIn: Boolean = true, syncSheetOpen: Boolean = false, menuOpen: Boolean = false, showReadiness: Boolean = false,
        area: StaffArea = StaffArea.WORK, staffApplicationOpen: Boolean = false, workersOpen: Boolean = false,
        workerCardOpen: Boolean = false, workerTaskOpen: Boolean = false, sectionOpen: Boolean = false, sectionCardOpen: Boolean = false, reportOpen: Boolean = false, signalsOpen: Boolean = false, newTaskOpen: Boolean = false, panelOpen: Boolean = false,
    ) = backStep(signedIn, syncSheetOpen, menuOpen, showReadiness, area, staffApplicationOpen, workersOpen, workerCardOpen, workerTaskOpen, sectionOpen, sectionCardOpen, reportOpen, signalsOpen, newTaskOpen, panelOpen)

    @Test fun mainListAndLoginLeaveTheApp() {
        assertNull(step())
        assertNull(step(area = StaffArea.HOME))
        assertNull(step(signedIn = false, workerTaskOpen = true))
    }

    @Test fun workerTaskReturnsToList() = assertEquals(BackStep.CLOSE_WORKER_TASK, step(workerTaskOpen = true))

    @Test fun overlaysCloseFirst() {
        assertEquals(BackStep.CLOSE_SYNC_SHEET, step(syncSheetOpen = true, workerTaskOpen = true, menuOpen = true))
        assertEquals(BackStep.CLOSE_MENU, step(menuOpen = true, workerTaskOpen = true))
    }

    @Test fun reportClosesBeforeTheCardUnderIt() = assertEquals(BackStep.CLOSE_REPORT, step(reportOpen = true, workerTaskOpen = true, staffApplicationOpen = true))

    @Test fun cardOpenedFromSignalsReturnsToSignals() {
        assertEquals(BackStep.CLOSE_STAFF_APPLICATION, step(signalsOpen = true, staffApplicationOpen = true))
        assertEquals(BackStep.CLOSE_SIGNALS, step(signalsOpen = true))
    }

    @Test fun newTaskClosesAfterTheCardOverIt() {
        assertEquals(BackStep.CLOSE_NEW_TASK, step(newTaskOpen = true, signalsOpen = true))
        assertEquals(BackStep.CLOSE_STAFF_APPLICATION, step(newTaskOpen = true, staffApplicationOpen = true))
    }

    @Test fun staffScreensStepBackOneLevel() {
        assertEquals(BackStep.CLOSE_STAFF_APPLICATION, step(staffApplicationOpen = true, workersOpen = true))
        assertEquals(BackStep.CLOSE_WORKER_CARD, step(workersOpen = true, workerCardOpen = true))
        assertEquals(BackStep.CLOSE_WORKERS, step(workersOpen = true))
    }

    @Test fun profileAndReadinessReturnToList() {
        assertEquals(BackStep.CLOSE_READINESS, step(area = StaffArea.MORE, showReadiness = true))
        assertEquals(BackStep.TO_MAIN_LIST, step(area = StaffArea.MORE))
        assertEquals(BackStep.TO_MAIN_LIST, step(area = StaffArea.OBJECTS))
    }

    @Test fun serverSectionStepsBackFromCardToListToQueue() {
        assertEquals(BackStep.CLOSE_SECTION_CARD, step(sectionOpen = true, sectionCardOpen = true))
        assertEquals(BackStep.CLOSE_SECTION, step(sectionOpen = true))
        assertEquals(BackStep.CLOSE_MENU, step(sectionOpen = true, menuOpen = true))
    }

    @Test fun taskOpenedFromTheResidentReturnsToTheResident() {
        assertEquals(BackStep.CLOSE_STAFF_APPLICATION, step(panelOpen = true, staffApplicationOpen = true))
        assertEquals(BackStep.CLOSE_PANEL, step(panelOpen = true))
    }
}
