package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT

class CoreAppVersionTest {
    private val sha = "b".repeat(64)
    private fun version(latest: Int, min: Int, extra: String = "") = """{"platform":"android","latestBuild":$latest,"latestVersion":"2.1.0",
        "minBuild":$min,"downloadUrl":"https://core.example.test/a.apk","sha256":"$sha","sizeBytes":1234,"notes":"Первое\nВторое"$extra}"""

    @Before fun setUp() { CoreHttp.lastVersionCheck = 0; CoreClient.appBuild = 7 }
    @After fun tearDown() { CoreHttp.lastVersionCheck = 0; CoreClient.appBuild = 0 }

    @Test fun newerBuildIsOptionalAndOlderThanMinimumIsMandatory() {
        val optional = coreAppUpdate(JSONObject(version(9, 5)), installedBuild = 7)!!
        assertEquals("2.1.0", optional.version)
        assertEquals(9, optional.build)
        assertEquals(1234L, optional.sizeBytes)
        assertEquals(listOf("Первое", "Второе"), optional.changelog)
        assertFalse(optional.mandatory)
        assertTrue(coreAppUpdate(JSONObject(version(9, 8)), installedBuild = 7)!!.mandatory)
    }

    @Test fun sameOrUnknownBuildOrBadFileIsNoUpdate() {
        assertNull(coreAppUpdate(JSONObject(version(7, 0)), installedBuild = 7))
        assertNull(coreAppUpdate(JSONObject(version(0, 0)), installedBuild = 7))
        assertNull(coreAppUpdate(JSONObject(version(9, 0)), installedBuild = 0))
        assertNull(coreAppUpdate(JSONObject(version(9, 0).replace("https://", "http://")), installedBuild = 7))
        assertNull(coreAppUpdate(JSONObject(version(9, 0).replace("\"sizeBytes\":1234,", "")), installedBuild = 7))
    }

    @Test fun successfulRequestAsksCoreForVersionAtMostOncePerHalfHour() {
        val stub = CoreStub(mapOf(
            "GET /me" to (200 to CoreStub.me("tasks.view" to "own")),
            "GET /tasks" to (200 to """{"items":[]}"""),
            "GET /app/version?platform=android" to (200 to version(9, 5)),
        ))
        val updates = mutableListOf<StaffAppUpdate>()
        val api = WorkerApi(ROOT, onAppUpdate = { updates += it }) { stub.open(it) }
        api.me("t-version")
        api.me("t-version-2")
        assertEquals(1, stub.paths().count { it.startsWith("GET /app/version") })
        assertEquals(1, updates.size)
        assertEquals(9, updates.single().build)
        assertFalse(updates.single().mandatory)
        assertEquals(null, stub.calls.first { it.url.path == "/app/version" }.getRequestProperty("Authorization"))
    }

    @Test fun versionCheckFailureDoesNotBreakWork() {
        val stub = CoreStub(mapOf("GET /me" to (200 to CoreStub.me("tasks.view" to "own")), "GET /app/version?platform=android" to (500 to "{}")))
        val updates = mutableListOf<StaffAppUpdate>()
        WorkerApi(ROOT, onAppUpdate = { updates += it }) { stub.open(it) }.me("t-version-3")
        assertTrue(updates.isEmpty())
    }

    @Test fun requiredUpdateCarriesBuildNumber() {
        val stub = CoreStub(mapOf("GET /tasks" to (426 to """{"code":"app_update_required","message":"Обновитесь","update":${version(9, 9)}}""")))
        var update: StaffAppUpdate? = null
        val api = WorkerApi(ROOT, onAppUpdate = { update = it }) { stub.open(it) }
        runCatching { api.start("w-5", 999, "k") }
        assertEquals(9, update?.build)
        assertTrue(update!!.mandatory)
    }
}
