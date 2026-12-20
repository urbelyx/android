package ru.urbelyx.staff.network

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.ArrayDeque
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class WorkerApiTest {
    @Test
    fun workerFlowUsesHttpsScopedRoutesAndStableIdempotencyHeaders() {
        val replies = ArrayDeque(
            listOf(
                Reply(200, """{"accessToken":"token-123","user":{"login":"worker.1","displayName":"Иван"}}"""),
                Reply(200, """{"applications":[{"id":41,"publicNumber":"З-41","topic":"Подъезд","status":"new","address":"Дом 1"}]}"""),
                Reply(200, application("in_progress", null)),
                Reply(200, application("in_progress", null)),
                Reply(201, """{"attachmentId":9,"replayed":false}"""),
                Reply(200, application("awaiting_review", "pending")),
                Reply(204, ""),
            ),
        )
        val calls = mutableListOf<StubConnection>()
        val api = WorkerApi("https://staff.example.test", appVersionName = "1.2.3") { url ->
            StubConnection(url, replies.removeFirst()).also(calls::add)
        }

        val session = api.login("worker.1", "test-password")
        assertEquals("Иван", session.displayName)
        assertEquals("worker.1", session.login)
        assertEquals("З-41", api.applications(session.token).single().publicNumber)
        assertEquals("in_progress", api.start(session.token, 41, "start-key").status)
        api.reportProgress(session.token, 41, "progress-key", "Ждём доступа в подвал")
        api.uploadPhoto(session.token, 41, "photo-key", "image/jpeg", byteArrayOf(1, 2, 3))
        val completed = api.complete(session.token, 41, "complete-key", "Работа выполнена")
        api.logout(session.token)

        assertEquals(
            listOf(
                "/api/worker/v1/auth/login",
                "/api/worker/v1/applications?status=open",
                "/api/worker/v1/applications/41/start",
                "/api/worker/v1/applications/41/progress",
                "/api/worker/v1/applications/41/photos",
                "/api/worker/v1/applications/41/complete",
                "/api/worker/v1/auth/logout",
            ),
            calls.map { it.url.path + (it.url.query?.let { query -> "?$query" } ?: "") },
        )
        assertEquals("Bearer token-123", calls[2].getRequestProperty("Authorization"))
        assertEquals("1.2.3", calls[0].getRequestProperty("X-Staff-App-Version"))
        assertEquals("1.2.3", calls[4].getRequestProperty("X-Staff-App-Version"))
        assertEquals("start-key", calls[2].getRequestProperty("Idempotency-Key"))
        assertEquals("progress-key", calls[3].getRequestProperty("Idempotency-Key"))
        assertEquals("POST", calls[3].requestMethod)
        assertEquals("photo-key", calls[4].getRequestProperty("Idempotency-Key"))
        assertEquals("image/jpeg", calls[4].getRequestProperty("Content-Type"))
        assertEquals(listOf<Byte>(1, 2, 3), calls[4].body.toByteArray().toList())
        assertEquals("complete-key", calls[5].getRequestProperty("Idempotency-Key"))
        assertEquals("awaiting_review", completed.status)
        assertEquals("pending", completed.completionReportState)
        assertEquals("POST", calls[6].requestMethod)
    }

    @Test
    fun requiredUpdateResponseIsReportedWithVersionHeader() {
        val replies = ArrayDeque(listOf(Reply(426, """{"error":{"code":"app_update_required","message":"Обновитесь"},"update":{"available":true,"version":"1.2.0","minimumSupportedVersion":"1.1.0","changelog":["Исправления"],"downloadUrl":"https://staff.example.test/urbelyx-staff.apk","sha256":"${"a".repeat(64)}","sizeBytes":123}}""")))
        val calls = mutableListOf<StubConnection>()
        var update: StaffAppUpdate? = null
        val api = WorkerApi("https://staff.example.test", appVersionName = "1.0.0", onAppUpdate = { update = it }) { url -> StubConnection(url, replies.removeFirst()).also(calls::add) }
        val failure = assertThrows(WorkerApiException::class.java) { api.login("worker.1", "password") }
        assertEquals(426, failure.status)
        assertEquals("1.0.0", calls.single().getRequestProperty("X-Staff-App-Version"))
        assertEquals("1.2.0", update?.version)
        assertTrue(update?.mandatory == true)
    }

    @Test
    fun returnedReportCarriesWhatToFix() {
        val reply = Reply(200, """{"application":{"id":41,"publicNumber":"З-41","topic":"Подъезд","status":"in_progress","address":"Дом 1","completionReportState":"returned","completionReviewNote":"  Нет фото  "},"attachments":[]}""")
        val api = WorkerApi("https://staff.example.test") { url -> StubConnection(url, reply) }
        assertEquals("Нет фото", api.application("t", 41).application.completionReviewNote)
    }

    @Test
    fun olderCoreWithoutNoteGivesEmptyReason() {
        val api = WorkerApi("https://staff.example.test") { url -> StubConnection(url, Reply(200, application("in_progress", "returned"))) }
        assertEquals("", api.application("t", 41).application.completionReviewNote)
    }

    @Test
    fun rejectsNonHttpsServerAddress() {
        assertThrows(IllegalArgumentException::class.java) { WorkerApi("http://staff.example.test") }
    }

    private fun application(status: String, reportState: String?) =
        """{"application":{"id":41,"publicNumber":"З-41","topic":"Подъезд","status":"$status","address":"Дом 1","completionReportState":${reportState?.let { "\"$it\"" } ?: "null"}}}"""

    private data class Reply(val status: Int, val text: String)

    private class StubConnection(url: URL, private val reply: Reply) : HttpURLConnection(url) {
        val body = ByteArrayOutputStream()

        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode(): Int = reply.status
        override fun getInputStream(): InputStream = ByteArrayInputStream(reply.text.toByteArray(Charsets.UTF_8))
        override fun getErrorStream(): InputStream = ByteArrayInputStream(reply.text.toByteArray(Charsets.UTF_8))
        override fun getOutputStream(): OutputStream = body
    }
}
