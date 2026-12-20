package ru.urbelyx.staff.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.urbelyx.staff.network.FieldResult

class CompletionPayloadTest {
    @Test fun plainReportStaysPlainTextForOldQueuedOperations() {
        assertEquals("Заменил кран.", CompletionPayload.encode("Заменил кран.", null))
        val (text, result) = CompletionPayload.decode("Заменил кран.")
        assertEquals("Заменил кран.", text)
        assertNull(result)
        // A report that merely looks like JSON is still plain text.
        assertEquals("{\"a\":1}" to null, CompletionPayload.decode("{\"a\":1}"))
    }

    @Test fun electricianResultTravelsWithTheReport() {
        val result = FieldResult("done", "12345.6", "П 0042")
        val payload = CompletionPayload.encode("Выполнено. Показания: 12345.6.", result)
        assertEquals("Выполнено. Показания: 12345.6." to result, CompletionPayload.decode(payload))
    }
}
