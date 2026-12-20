package ru.urbelyx.app.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Вход по коду от мастера (договор 0.15.0), без сети. Коды выдуманные. */
class LoginCodeApiTest {
    private var lastUrl = ""
    private var lastBody: String? = null
    private fun api(status: Int, body: String) = PlatformApi("https://core.example/", "2.0.0") { _, url, _, payload ->
        lastUrl = url; lastBody = payload
        HttpResponse(status, body)
    }

    @Test fun qrAndTypedCodesGiveEightDigits() {
        assertEquals("12345678", loginCodeDigits("URBELYX-STAFF-LOGIN:12345678"))
        assertEquals("12345678", loginCodeDigits(" 1234-5678 "))
        assertNull(loginCodeDigits("https://example.com/12345678"))
        assertNull(loginCodeDigits("1234567"))
    }

    @Test fun loginByCodeSendsCodeAndClient() {
        val s = api(200, """{"token":"k","expiresAt":"2027-01-19T00:00:00Z","mustChangePassword":false,"mustSetUpSecondFactor":false}""").loginByCode("12345678")
        assertEquals("k", s.token)
        assertEquals("https://core.example/auth/code", lastUrl)
        val body = JSONObject(lastBody!!)
        assertEquals("12345678", body.getString("code"))
        assertEquals("android", body.getString("client"))
    }

    @Test fun wrongCodeIsRecognised() {
        try { api(401, """{"code":"invalid_code","message":"x"}""").loginByCode("12345678") } catch (e: ApiError) { assertTrue(e.invalidCode); return }
        error("должно было упасть")
    }

    @Test fun masterGetsCodeAndQr() {
        val c = api(200, """{"code":"87654321","expiresAt":"2026-12-20T15:00:00Z","qr":"URBELYX-STAFF-LOGIN:87654321"}""").issueLoginCode("k", "p-7")
        assertEquals("https://core.example/people/p-7/login-code", lastUrl)
        assertEquals("87654321", c.code)
        assertEquals("URBELYX-STAFF-LOGIN:87654321", c.qr)
    }
}
