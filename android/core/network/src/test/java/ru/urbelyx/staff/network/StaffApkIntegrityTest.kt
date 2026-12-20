package ru.urbelyx.staff.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StaffApkIntegrityTest {
    private val correctHash = "a".repeat(64)

    @Test
    fun acceptsOnlyMatchingSha256AndSize() {
        assertTrue(StaffApkIntegrity.matches(correctHash, 123, correctHash, 123))
        assertFalse(StaffApkIntegrity.matches("b".repeat(64), 123, correctHash, 123))
        assertFalse(StaffApkIntegrity.matches(correctHash, 122, correctHash, 123))
        assertFalse(StaffApkIntegrity.matches("bad", 123, correctHash, 123))
    }
}
