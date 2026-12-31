package ru.urbelyx.staff.work

import androidx.compose.runtime.snapshots.Snapshot
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.network.SignalsApi
import ru.urbelyx.staff.network.WorkerApiException

/** Вход закрыли, пока телефон был без связи: список заявок оставался на экране, пока человек сам не нажмёт «Обновить». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClosedSignInTest {
    private fun state(answer: () -> Int) = SignalsState(SignalsApi("https://core.example.test") { url -> Reply(url, answer) })

    private class Reply(url: URL, private val answer: () -> Int) : HttpURLConnection(url) {
        private val body = """{"code":"device_approval_required","message":"Телефон ждёт подтверждения","items":[]}""".toByteArray()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode(): Int = answer()
        override fun getInputStream() = ByteArrayInputStream(body)
        override fun getErrorStream() = ByteArrayInputStream(body)
    }

    @Test fun onlyRefusedSignInCountsAsClosed() {
        // SignalsState держит состояние Compose. Пишем в отдельный снимок: записи в общее состояние вне экрана мешали экранным тестам, идущим следом.
        val snapshot = Snapshot.takeMutableSnapshot()
        try { snapshot.enter { runBlocking { check() } } } finally { snapshot.dispose() }
    }

    private suspend fun check() {
        var answer: () -> Int = { throw IOException("нет сети") }
        val signals = state { answer() }
        signals.refresh("t"); assertFalse("нет сети", signals.signedOut); assertTrue("нет сети", signals.unreachable)
        answer = { 503 }
        signals.refresh("t"); assertFalse("сервер недоступен", signals.signedOut); assertFalse("ядро ответило", signals.unreachable)
        answer = { 401 }
        signals.refresh("t"); assertTrue("вход закрыт", signals.signedOut)
        answer = { 200 }
        signals.refresh("t"); assertFalse("вошли заново", signals.signedOut)
        // Телефон не подтверждён: связь есть, список закрыт. Говорим словами ядра, а не «нет связи».
        answer = { 403 }
        signals.refresh("t"); assertEquals("Телефон ждёт подтверждения", signals.closed); assertTrue(signals.stale); assertFalse(signals.unreachable)
        answer = { 200 }
        signals.refresh("t"); assertNull("подтвердили", signals.closed); assertFalse(signals.stale)
    }

    @Test fun refusedSignInSpeaksInCoreWords() {
        assertEquals("Телефон ждёт подтверждения", signInClosedText(WorkerApiException(403, "Телефон ждёт подтверждения", "device_approval_required")))
        assertNull("обычный отказ в праве", signInClosedText(WorkerApiException(403, "Нет доступа", "forbidden")))
        assertNull("нет сети", signInClosedText(IOException("нет сети")))
    }
}
