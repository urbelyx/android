package ru.urbelyx.staff.network

import org.json.JSONObject

data class StaffAppUpdate(
    val version: String,
    val minimumSupportedVersion: String,
    val changelog: List<String>,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val mandatory: Boolean = false,
) {
    companion object {
        private val versionPattern = Regex("^(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)$")

        fun from(response: JSONObject, mandatory: Boolean = false): StaffAppUpdate? {
            val update = response.optJSONObject("update") ?: return null
            if (!update.optBoolean("available")) return null
            val changes = update.optJSONArray("changelog") ?: return null
            return StaffAppUpdate(
                version = update.optString("version"),
                minimumSupportedVersion = update.optString("minimumSupportedVersion"),
                changelog = (0 until changes.length()).map { changes.optString(it) }.filter(String::isNotBlank),
                downloadUrl = update.optString("downloadUrl"),
                sha256 = update.optString("sha256"),
                sizeBytes = update.optLong("sizeBytes"),
                mandatory = mandatory,
            ).takeIf {
                versionPattern.matches(it.version) && versionPattern.matches(it.minimumSupportedVersion)
                    && it.downloadUrl.startsWith("https://") && it.sha256.matches(Regex("[a-f0-9]{64}"))
                    && it.sizeBytes in 1..250_000_000 && it.changelog.size <= 30 && it.changelog.all { line -> line.length <= 300 }
            }
        }
    }
}

/** A dismissed optional release stays hidden for this process; mandatory updates always show. */
fun shouldShowStaffAppUpdate(version: String, mandatory: Boolean, dismissedVersion: String?): Boolean =
    mandatory || version != dismissedVersion
