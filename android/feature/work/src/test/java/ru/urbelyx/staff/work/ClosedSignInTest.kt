package ru.urbelyx.staff.work

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.network.SignalsApi

/** Вход закрыли, пока телефон был без связи: список заявок оставался на экране, пока человек сам не нажмёт «Обновить». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClosedSignInTest {
    private fun state(answer: () -> Int) = SignalsState(SignalsApi("https://core.example.test") { url -> Reply(url, answer) })

    private class Reply(url: URL, private val answer: () -> Int) : HttpURLConnection(url) {
        private val body = """{"code":"x","message":"x","items":[]}""".toByteArray()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode(): Int = answer()
        override fun getInputStream() = ByteArrayInputStream(body)
        override fun getErrorStream() = ByteArrayInputStream(body)
    }

    @Test fun onlyRefusedSignInCountsAsClosed() = runBlocking {
        var answer: () -> Int = { throw IOException("нет сети") }
        val signals = state { answer() }
        signals.refresh("t"); assertFalse("нет сети", signals.signedOut)
        answer = { 503 }
        signals.refresh("t"); assertFalse("сервер недоступен", signals.signedOut)
        answer = { 401 }
        signals.refresh("t"); assertTrue("вход закрыт", signals.signedOut)
        answer = { 200 }
        signals.refresh("t"); assertFalse("вошли заново", signals.signedOut)
    }
}
