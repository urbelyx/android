package ru.urbelyx.staff.work

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ru.urbelyx.staff.network.TaskReportsApi

/** Заявку забрали: её отчёты ядро прежнему исполнителю не отдаёт (404), его собственный отчёт отдаёт. */
@RunWith(RobolectricTestRunner::class)
class ReportOfTakenTaskTest {
    private val id = "66666666-6666-4666-8666-666666666667"
    private val report = """{"id":"$id","taskId":"t-9161","taskNumber":9161,"authorId":"me","state":"accepted"}"""

    private inner class Core(url: URL) : HttpURLConnection(url) {
        private val found = url.path.endsWith("/task-reports/$id")
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = if (found) 200 else 404
        override fun getInputStream(): InputStream = ByteArrayInputStream(report.toByteArray())
        override fun getErrorStream(): InputStream = ByteArrayInputStream("""{"code":"not_found","message":"нет"}""".toByteArray())
    }

    @Test fun ownReportIsKnownAfterTheTaskIsTaken() = runBlocking {
        val state = ReportsState(TaskReportsApi("https://core.example.test", openConnection = ::Core))
        state.loadTask("token", 9161)
        assertEquals(emptyList<String>(), state.ofTask.map { it.state })
        state.sentReport = { number -> id.takeIf { number == 9161L } }
        state.loadTask("token", 9161)
        assertEquals(listOf("accepted"), state.ofTask.map { it.state })
    }
}
