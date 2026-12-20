package ru.urbelyx.app.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Доверенный телефон (договор 0.16.0) и коды входа в панель, без сети. Данные выдуманные. */
class TrustedDeviceApiTest {
    private var lastUrl = ""
    private var lastMethod = ""
    private var lastBody: String? = null
    private fun api(status: Int, body: String) = PlatformApi("https://core.example/", "2.0.0") { method, url, _, payload ->
        lastMethod = method; lastUrl = url; lastBody = payload
        HttpResponse(status, body)
    }

    @Test fun totpMatchesRfc6238() {
        // Открытый пример из RFC 6238: образец — ASCII «12345678901234567890» в base32.
        val rfcSample = "GEZDGNBVGY3TQOJQ".repeat(2)
        assertEquals("287082", Totp.code(rfcSample, 59))
        assertEquals("081804", Totp.code(rfcSample, 1111111109))
        assertEquals(1, Totp.secondsLeft(59))
    }

    @Test fun loginSendsDeviceAndReadsApproval() {
        val core = api(200, """{"token":"k","expiresAt":"2027-01-19T00:00:00Z","mustChangePassword":false,"mustSetUpSecondFactor":false,"deviceApproval":"pending"}""")
        core.device = "3f0c6c1e-6a58-4b54-9a4f-1d1b2c3d4e5f" to "Samsung A52"
        val s = core.login("ivan.test", "secret")
        assertEquals("pending", s.deviceApproval)
        val body = JSONObject(lastBody!!)
        assertEquals("3f0c6c1e-6a58-4b54-9a4f-1d1b2c3d4e5f", body.getString("deviceId"))
        assertEquals("Samsung A52", body.getString("deviceName"))
        core.loginByCode("12345678")
        assertTrue(JSONObject(lastBody!!).has("deviceId"))
    }

    @Test fun waitingThenApprovedWithSecretOnce() {
        val waiting = api(200, """{"state":"pending","waitingFor":"Начальник участка ЖЭУ-1: Тестов Т. Т.","message":"Ждём начальника","secret":null}""").trustedDevice("k")
        assertEquals("pending", waiting.state)
        assertEquals("Начальник участка ЖЭУ-1: Тестов Т. Т.", waiting.waitingFor)
        assertNull(waiting.secret)
        val approved = api(200, """{"state":"approved","secret":"JBSWY3DPEHPK3PXP"}""").trustedDevice("k")
        assertEquals("JBSWY3DPEHPK3PXP", approved.secret)
        assertTrue(ApiError.from(403, """{"code":"device_approval_required","message":"x"}""").deviceApprovalRequired)
    }

    @Test fun loginRequestAnswerCarriesNumber() {
        val list = api(200, """{"items":[{"id":"0b7c1c5e-8f3a-4f61-9a2e-2d0f3c8e9a11","client":"web","where":"Панель, Chrome, Windows","choices":["12","47","83"],"createdAt":"2026-12-20T10:00:00Z","expiresAt":"2026-12-20T10:02:00Z"}]}""").loginRequests("k")
        assertEquals(listOf("12", "47", "83"), list.single().choices)
        api(204, "").decideLoginRequest("k", list.single().id, approve = true, number = "47")
        assertEquals("https://core.example/me/login-requests/0b7c1c5e-8f3a-4f61-9a2e-2d0f3c8e9a11", lastUrl)
        val body = JSONObject(lastBody!!)
        assertEquals("approve", body.getString("decision"))
        assertEquals("47", body.getString("number"))
        api(204, "").decideLoginRequest("k", list.single().id, approve = false, number = null)
        assertFalse(JSONObject(lastBody!!).has("number"))
    }

    @Test fun chiefApprovesPhone() {
        val d = api(200, """{"items":[{"id":"d-1","personId":"p-1","personName":"Тестов Т. Т.","name":"Samsung A52","state":"pending","createdAt":"2026-12-20T10:00:00Z"}]}""").pendingDevices("k")
        assertEquals("Samsung A52", d.single().name)
        api(204, "").approveDevice("k", "p-1", "d-1")
        assertEquals("POST", lastMethod)
        assertEquals("https://core.example/people/p-1/devices/d-1/approve", lastUrl)
    }
}
