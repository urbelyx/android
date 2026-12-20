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
    /** Номер сборки (versionCode) новой версии; 0 — неизвестен. Скачанный APK должен иметь именно его. */
    val build: Int = 0,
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

/**
 * Ответ ядра `GET /app/version`: обновление есть, если объявленная сборка новее установленной.
 * Обязательное — когда установленная ниже `minBuild` (ядро всё равно ответит 426).
 */
fun coreAppUpdate(version: JSONObject, installedBuild: Int): StaffAppUpdate? {
    val latestBuild = version.optInt("latestBuild")
    if (installedBuild <= 0 || latestBuild <= installedBuild) return null
    val name = version.optString("latestVersion").ifBlank { return null }
    val update = StaffAppUpdate(
        version = name,
        minimumSupportedVersion = name,
        changelog = version.optString("notes").lines().map(String::trim).filter(String::isNotBlank).take(30).map { it.take(300) },
        downloadUrl = version.optString("downloadUrl"),
        sha256 = version.optString("sha256"),
        sizeBytes = version.optLong("sizeBytes"),
        mandatory = installedBuild < version.optInt("minBuild"),
        build = latestBuild,
    )
    return update.takeIf {
        it.downloadUrl.startsWith("https://") && it.sha256.matches(Regex("[a-f0-9]{64}")) && it.sizeBytes in 1..250_000_000
    }
}

/** A dismissed optional release stays hidden for this process; mandatory updates always show. */
fun shouldShowStaffAppUpdate(version: String, mandatory: Boolean, dismissedVersion: String?): Boolean =
    mandatory || version != dismissedVersion
