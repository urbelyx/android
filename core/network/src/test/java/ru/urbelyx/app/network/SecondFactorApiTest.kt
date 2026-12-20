package ru.urbelyx.app.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Второй шаг входа по договору 0.14.0, без сети. Секрет и коды выдуманные. */
class SecondFactorApiTest {
    private data class Sent(val method: String, val url: String, val body: String?)
    private val sent = mutableListOf<Sent>()

    private fun api(status: Int, body: String) = PlatformApi("https://core.example/", "2.0.0") { method, url, _, payload ->
        sent += Sent(method, url, payload)
        HttpResponse(status, body)
    }

    @Test fun loginWithoutCodeSendsNoCodeField() {
        api(200, """{"token":"k","expiresAt":"2027-01-19T00:00:00Z","mustChangePassword":false,"mustSetUpSecondFactor":false}""").login("ivan.test", "secret")
        assertFalse(JSONObject(sent.single().body!!).has("code"))
    }

    @Test fun loginAsksForCodeThenSendsIt() {
        try {
            api(401, """{"code":"second_factor_required","message":"Нужен код"}""").login("ivan.test", "secret")
            fail()
        } catch (e: ApiError) {
            assertTrue(e.secondFactorRequired)
        }
        val s = api(200, """{"token":"k","expiresAt":"2027-01-19T00:00:00Z","mustChangePassword":false,"mustSetUpSecondFactor":true}""")
            .login("ivan.test", "secret", "123456")
        assertEquals("123456", JSONObject(sent.last().body!!).getString("code"))
        assertTrue(s.mustSetUpSecondFactor)
    }

    @Test fun wrongCodeAndSetupRequiredAreRecognised() {
        assertTrue(ApiError.from(401, """{"code":"invalid_code","message":"x"}""").invalidCode)
        assertTrue(ApiError.from(403, """{"code":"second_factor_setup_required","message":"x"}""").secondFactorSetupRequired)
    }

    @Test fun setupConfirmStateAndReset() {
        val setup = api(200, """{"secret":"JBSWY3DPEHPK3PXP","uri":"otpauth://totp/Urbelyx:ivan.test?secret=JBSWY3DPEHPK3PXP"}""").startSecondFactorSetup("k")
        assertEquals("JBSWY3DPEHPK3PXP", setup.secret)
        assertEquals("https://core.example/auth/second-factor/setup", sent.last().url)
        api(204, "").confirmSecondFactor("k", "654321")
        assertEquals("654321", JSONObject(sent.last().body!!).getString("code"))
        assertEquals("https://core.example/auth/second-factor/confirm", sent.last().url)
        val state = api(200, """{"enabled":false,"required":true}""").secondFactor("k")
        assertTrue(state.required && !state.enabled)
        api(204, "").resetSecondFactor("k", "p-1")
        assertEquals("DELETE", sent.last().method)
        assertEquals("https://core.example/people/p-1/second-factor", sent.last().url)
    }
}
