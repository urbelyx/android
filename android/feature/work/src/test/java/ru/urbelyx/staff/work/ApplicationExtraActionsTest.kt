package ru.urbelyx.staff.work

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.urbelyx.staff.network.ForemanApplication

/** Кнопки «Без выезда» и «Ответить жителю» видны только по праву с сервера и подходящему состоянию заявки. */
class ApplicationExtraActionsTest {
    private fun app(status: String, reachable: Boolean = true) = ForemanApplication(1, "URB-1", status, "normal", "Т", "А", "", "", "", "", 3, "ЖЭУ", null, "", "",
        residentReachable = reachable)
    private val both = setOf(EXCEPTION_CLOSE_CAPABILITY, RESIDENT_REPLY_CAPABILITY)

    @Test fun rightsDecide() {
        assertEquals(false to false, extraActionsFor(app("new"), setOf("application.read")))
        assertEquals(true to false, extraActionsFor(app("new"), setOf(EXCEPTION_CLOSE_CAPABILITY)))
        assertEquals(false to true, extraActionsFor(app("in_progress"), setOf(RESIDENT_REPLY_CAPABILITY)))
    }

    @Test fun stateDecides() {
        // Начатую работу ядро без выезда не закрывает (409 bad_status): кнопки у неё нет.
        assertEquals(false to true, extraActionsFor(app("in_progress"), both))
        assertEquals(true to true, extraActionsFor(app("needs_clarification"), both))
        assertEquals(false to true, extraActionsFor(app("awaiting_review"), both))
        assertEquals(false to true, extraActionsFor(app("closed"), both))
        assertEquals(true to false, extraActionsFor(app("new", reachable = false), both))
    }
}
