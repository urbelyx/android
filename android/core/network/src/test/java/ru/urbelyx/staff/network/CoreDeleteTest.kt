package ru.urbelyx.staff.network

import org.junit.Assert.assertEquals
import org.junit.Test

/** Без типа данных Android сам подставляет к DELETE form-urlencoded, и ядро отвечает 415: телефон не отвязывался при выходе. */
class CoreDeleteTest {
    @Test fun deleteGoesAsJson() {
        val core = CoreStub(mapOf("DELETE /me/device" to (204 to "")))
        CoreHttp(CoreStub.ROOT, "1.0", null, core::open).json("DELETE", "/me/device", "t")
        val call = core.calls.single()
        assertEquals("{}", call.text())
        assertEquals("application/json; charset=utf-8", call.getRequestProperty("Content-Type"))
    }
}
