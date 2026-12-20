package ru.urbelyx.staff.network

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Регистрация токена push в Core (docs/staff-push.md): один и тот же контракт у сотрудника и исполнителя. */
class PushDeviceApiTest {
    private class Stub(url: URL, private val status: Int, private val body: String) : HttpURLConnection(url) {
        val sent = ByteArrayOutputStream()
        val headers = mutableMapOf<String, String>()
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getOutputStream(): OutputStream = sent
        override fun getInputStream(): InputStream = ByteArrayInputStream(body.toByteArray())
        override fun getErrorStream(): InputStream = ByteArrayInputStream(body.toByteArray())
        override fun setRequestProperty(key: String, value: String) { headers[key] = value }
    }

    @Test fun staffRegistersAndRemovesTheDeviceOfItsSession() {
        val calls = mutableListOf<Stub>()
        val replies = ArrayDeque(listOf(200 to """{"registered":true,"delivery":true}""", 204 to ""))
        val api = StaffMobileApi("https://staff.example.test", appVersionName = "1.2.0") { url -> replies.removeFirst().let { Stub(url, it.first, it.second) }.also(calls::add) }
        assertTrue(api.registerPushDevice("session", "fcm", "device-token-123456789"))
        api.unregisterPushDevice("session")
        assertEquals("https://staff.example.test/api/staff-mobile/v1/push/device", calls[0].url.toString())
        assertEquals("PUT", calls[0].requestMethod)
        assertEquals("Bearer session", calls[0].headers["Authorization"])
        val body = JSONObject(calls[0].sent.toString())
        assertEquals("fcm", body.getString("provider"))
        assertEquals("device-token-123456789", body.getString("token"))
        assertEquals("DELETE", calls[1].requestMethod)
    }

    @Test fun workerUsesTheWorkerContourAndReadsServerSwitch() {
        val calls = mutableListOf<Stub>()
        val api = WorkerApi("https://staff.example.test", appVersionName = "1.2.0") { url -> Stub(url, 200, """{"registered":true,"delivery":false}""").also(calls::add) }
        assertFalse(api.registerPushDevice("session", "rustore", "rustore-token-123456789"))
        assertEquals("https://staff.example.test/api/worker/v1/push/device", calls.single().url.toString())
    }

    @Test fun oldCoreWithoutPushModuleIsAPlainError() {
        val api = WorkerApi("https://staff.example.test") { url -> Stub(url, 404, """{"error":{"code":"not_found","message":"Не найдено"}}""") }
        assertEquals(404, assertThrows(WorkerApiException::class.java) { api.registerPushDevice("session", "fcm", "device-token-123456789") }.status)
        assertThrows(IllegalArgumentException::class.java) { api.registerPushDevice("session", "hms", "device-token-123456789") }
    }
}
