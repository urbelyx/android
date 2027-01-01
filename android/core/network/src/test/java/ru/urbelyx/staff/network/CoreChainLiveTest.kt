package ru.urbelyx.staff.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * Живая часть сквозной проверки заявки (urbelyx/infra, chain/run.sh): начальник и работник ходят в настоящее ядро
 * теми же запросами, что и экраны приложения. Без CHAIN_URL пропускается.
 */
class CoreChainLiveTest {
    private val core = System.getenv("CHAIN_URL").orEmpty()
    private val password = "chain-password-1"

    /** Приложение принимает только https; проверочное ядро рядом — по http, поэтому подменяется само соединение. */
    private fun open(url: URL) = URL(core + url.file).openConnection() as HttpURLConnection
    private val worker = WorkerApi("https://core.example.test", openConnection = ::open)
    private val staff = StaffMobileApi("https://core.example.test", openConnection = ::open)

    @Test
    fun chiefAndWorkerTakeTaskThroughReviewReturnAndRedo() {
        assumeTrue(core.isNotBlank())
        val number = System.getenv("CHAIN_NUMBER").toLong()
        val chief = staff.login(System.getenv("CHAIN_CHIEF"), password, "").token
        val service = staff.departments(chief).single().id

        assertTrue(staff.wholeQueue(chief, service, "new").items.any { it.id == number })
        val person = staff.assignees(chief, service).single { it.id == CoreIds.number(System.getenv("CHAIN_WORKER_ID")) }
        assertEquals(person.id, staff.assign(chief, number, person.id, newOperationId()).assigneeUserId)

        val me = worker.login(System.getenv("CHAIN_WORKER"), password).token
        assertEquals(listOf(number), worker.applications(me).map { it.id })
        assertEquals("in_progress", worker.start(me, number, newOperationId()).status)
        // Житель узнаёт о ходе раз в 15 секунд — даём ядру заметить «в работе».
        Thread.sleep(17_000)
        report(me, number, "Подтянул гайку")

        val first = staff.completionReports(chief, number).single()
        assertEquals("pending" to 1, first.state to first.attachments.size)
        assertArrayEquals(JPEG_START, staff.attachment(chief, number, first.attachments.single().id).take(2).toByteArray())
        staff.reviewCompletion(chief, number, first.id, "return", "Ещё капает", newOperationId())

        val back = worker.applications(me).single()
        assertEquals("needs_clarification" to "Ещё капает", back.status to back.completionReviewNote)
        worker.start(me, number, newOperationId())
        Thread.sleep(17_000)
        report(me, number, "Заменил прокладку и проверил")
        assertEquals("awaiting_review", staff.application(chief, number).status)
    }

    private fun report(token: String, number: Long, text: String) {
        worker.uploadPhoto(token, number, newOperationId(), "image/jpeg", JPEG)
        assertEquals("awaiting_review", worker.complete(token, number, newOperationId(), text).status)
    }

    private companion object {
        val JPEG_START = byteArrayOf(0xFF.toByte(), 0xD8.toByte())

        /** Настоящий маленький снимок: ядро делает из него уменьшенную копию. */
        val JPEG: ByteArray = Base64.getDecoder().decode(
            "/9j/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNywtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREy" +
                "YVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT0//wAARCAAwAEADASIAAhEBAxEB/8QAFQAB" +
                "AQAAAAAAAAAAAAAAAAAAAAX/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAAAAT/xAAUEQEAAAAAAAAAAAAAAAAAAA" +
                "AA/9oADAMBAAIRAxEAPwCsAtSAAAAAAAAAAAAAAAAAAAAAAP/Z",
        )
    }
}
