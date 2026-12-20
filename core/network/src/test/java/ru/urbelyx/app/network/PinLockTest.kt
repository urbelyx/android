package ru.urbelyx.app.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinLockTest {
    private class MemoryStore : PinStore {
        override var salt: ByteArray? = null
        override var hash: ByteArray? = null
        override var failures: Int = 0
    }

    @Test fun rightPinOpensAndResetsFailures() {
        val store = MemoryStore()
        val lock = PinLock(store).apply { set("1234") }
        assertEquals(PinResult.Wrong(4), lock.check("0000"))
        assertEquals(PinResult.Ok, lock.check("1234"))
        assertEquals(0, store.failures)
    }

    @Test fun pinIsNotStoredAsIs() {
        val store = MemoryStore()
        PinLock(store).set("1234")
        assertFalse(String(store.hash!!, Charsets.ISO_8859_1).contains("1234"))
    }

    @Test fun fiveMistakesEraseThePin() {
        val lock = PinLock(MemoryStore()).apply { set("1234") }
        repeat(4) { lock.check("9999") }
        assertEquals(PinResult.Reset, lock.check("9999"))
        assertFalse(lock.isSet)
    }

    @Test fun onlyFourDigits() {
        assertTrue(PinLock.valid("0420"))
        assertFalse(PinLock.valid("12a4"))
        assertFalse(PinLock.valid("12345"))
    }
}
