package ru.urbelyx.staff.network

import java.security.MessageDigest

object StaffApkIntegrity {
    fun matches(actualSha256: String, actualSizeBytes: Long, expectedSha256: String, expectedSizeBytes: Long): Boolean {
        if (actualSizeBytes <= 0 || actualSizeBytes != expectedSizeBytes) return false
        if (!actualSha256.matches(Regex("[a-fA-F0-9]{64}")) || !expectedSha256.matches(Regex("[a-fA-F0-9]{64}"))) return false
        return MessageDigest.isEqual(actualSha256.lowercase().toByteArray(), expectedSha256.lowercase().toByteArray())
    }
}
