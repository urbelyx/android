package ru.urbelyx.staff.network

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.ArrayDeque
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StaffAppLoginApiTest {
    @Test
    fun totpStepReusesChallengeWithoutSendingPasswordAgain() {
        val replies = ArrayDeque(listOf(
            Reply(428, """{"error":{"code":"totp_required","message":"Введите код"},"challengeToken":"challenge-token"}"""),
            Reply(200, """{"accountType":"staff","accessToken":"staff-token","user":{"id":8,"login":"operator","displayName":"Диспетчер"},"capabilities":["queue.read","application.read"],"departmentIds":[3]}"""),
        ))
        val calls = mutableListOf<StubConnection>()
        val api = StaffAppLoginApi("https://staff.example.test", appVersionName = "1.2.3") { url ->
            StubConnection(url, replies.removeFirst()).also(calls::add)
        }

        val challenge = assertThrows(StaffAppLoginException::class.java) { api.login("operator", "secret") }
        assertEquals("totp_required", challenge.code)
        assertEquals("challenge-token", challenge.challengeToken)
        val result = api.completeTotp(requireNotNull(challenge.challengeToken), "123456")

        assertEquals("staff", result.accountType)
        assertEquals("staff-token", result.staffSession?.token)
        assertEquals("1.2.3", calls.first().getRequestProperty("X-Staff-App-Version"))
        assertEquals("1.2.3", calls.last().getRequestProperty("X-Staff-App-Version"))
        assertEquals(listOf("/api/staff-app/v1/auth/login", "/api/staff-app/v1/auth/totp"), calls.map { it.url.path })
        val loginBody = calls[0].body.toString(Charsets.UTF_8.name())
        val totpBody = calls[1].body.toString(Charsets.UTF_8.name())
        assertTrue(loginBody.contains("\"password\":\"secret\""))
        assertFalse(loginBody.contains("totp"))
        assertFalse(totpBody.contains("password"))
        assertFalse(totpBody.contains("operator"))
        assertTrue(totpBody.contains("\"challengeToken\":\"challenge-token\""))
        assertTrue(totpBody.contains("\"totp\":\"123456\""))
    }

    @Test
    fun codeLoginSendsOnlyTheDigitsAndOpensTheWorkerSession() {
        val calls = mutableListOf<StubConnection>()
        val api = StaffAppLoginApi("https://staff.example.test") { url ->
            StubConnection(url, Reply(200, """{"accountType":"worker","accessToken":"worker-token","user":{"id":24,"login":"worker-24","displayName":"Исполнитель"}}""")).also(calls::add)
        }

        val result = api.loginWithCode("${WorkerLoginCode.QR_PREFIX}1234 5678")

        assertEquals("worker", result.accountType)
        assertEquals("worker-token", result.workerSession?.token)
        assertEquals("/api/staff-app/v1/auth/code", calls.single().url.path)
        val body = calls.single().body.toString(Charsets.UTF_8.name())
        assertTrue(body.contains("\"code\":\"12345678\""))
        assertFalse(body.contains("password"))
        assertFalse(body.contains(WorkerLoginCode.QR_PREFIX))
    }

    @Test
    fun aMalformedCodeNeverReachesTheServer() {
        var calls = 0
        val api = StaffAppLoginApi("https://staff.example.test") { url -> calls++; StubConnection(url, Reply(200, "{}")) }
        val failure = assertThrows(StaffAppLoginException::class.java) { api.loginWithCode("1234") }
        assertEquals("invalid_code_format", failure.code)
        assertEquals(0, calls)
    }

    @Test
    fun aRejectedCodeKeepsTheServerMessage() {
        val api = StaffAppLoginApi("https://staff.example.test") { url ->
            StubConnection(url, Reply(401, """{"error":{"code":"invalid_credentials","message":"Код не подошёл: попросите мастера выдать новый."}}"""))
        }
        val failure = assertThrows(StaffAppLoginException::class.java) { api.loginWithCode("12345678") }
        assertEquals(401, failure.status)
        assertTrue(failure.message.contains("мастера"))
    }

    @Test
    fun loginCodeParsing() {
        assertEquals("12345678", WorkerLoginCode.parse("12345678"))
        assertEquals("12345678", WorkerLoginCode.parse(" 1234-5678 "))
        assertEquals("01234567", WorkerLoginCode.parse("urbelyx-staff-login:01234567"))
        listOf(null, "", "1234567", "123456789", "abcdefgh", "OTHER:12345678", "https://example.test/12345678").forEach {
            assertEquals(null, WorkerLoginCode.parse(it))
        }
        assertEquals("12345678", WorkerLoginCode.typed("12 34-56 78 9"))
    }

    @Test
    fun messengerLoginStartsWaitsAndSignsIn() {
        val replies = ArrayDeque(listOf(
            Reply(200, """{"channels":[{"channel":"telegram","label":"Telegram"},{"channel":"vk","label":"VK"},{"channel":"whatsapp","label":"WhatsApp"}]}"""),
            Reply(200, """{"requestToken":"req-token-0123456789abcdefghij","matchCode":47,"expiresAt":"2030-01-01T00:05:00Z","link":"https://t.me/urbelyx_bot?start=login_x"}"""),
            Reply(202, """{"status":"pending"}"""),
            Reply(200, """{"accountType":"worker","accessToken":"worker-token","user":{"id":24,"login":"w","displayName":"Исполнитель"}}"""),
            Reply(410, """{"error":{"code":"login_denied","message":"Вход отклонён в мессенджере."}}"""),
        ))
        val calls = mutableListOf<StubConnection>()
        val api = StaffAppLoginApi("https://staff.example.test") { url -> StubConnection(url, replies.removeFirst()).also(calls::add) }

        assertEquals(listOf(MessengerChannel("telegram", "Telegram"), MessengerChannel("vk", "VK")), api.messengerChannels())
        val start = api.startMessengerLogin("telegram")
        assertEquals(47, start.matchCode)
        assertEquals("https://t.me/urbelyx_bot?start=login_x", start.link)
        assertEquals(null, api.pollMessengerLogin(start.requestToken))
        assertEquals("worker-token", api.pollMessengerLogin(start.requestToken)?.workerSession?.token)
        val denied = assertThrows(StaffAppLoginException::class.java) { api.pollMessengerLogin(start.requestToken) }
        assertEquals(410, denied.status)
        assertEquals("login_denied", denied.code)
        assertEquals("GET", calls[0].requestMethod)
        assertEquals(listOf("/auth/messenger/channels", "/auth/messenger/start", "/auth/messenger/poll"), calls.take(3).map { it.url.path.removePrefix("/api/staff-app/v1") })
    }

    @Test
    fun rejectsNonHttpsServerAddress() {
        assertThrows(IllegalArgumentException::class.java) { StaffAppLoginApi("http://staff.example.test") }
    }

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
