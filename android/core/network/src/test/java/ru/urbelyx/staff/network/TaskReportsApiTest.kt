package ru.urbelyx.staff.network

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ME
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

class TaskReportsApiTest {
    private val id = "66666666-6666-4666-8666-666666666666"
    private val photo = "77777777-7777-4777-8777-777777777777"

    private fun report(state: String, extra: String = "") = """{"id":"$id","taskId":"$TASK","taskNumber":41,"authorId":"$ME","serviceId":"${CoreStub.SERVICE}",
        "chainId":"$id","revision":1,"text":"Заменил кран","state":"$state","photos":[{"id":"$photo","uploaded":true}],"photosExpected":2,"photosUploaded":1,
        "performedAt":"2026-12-23T05:00:00.000Z","composedAt":"2026-12-23T05:10:00.000Z","sentAt":"2026-12-23T07:00:00.000Z","receivedAt":"2026-12-23T07:00:01.000Z",
        "allowed":["confirm"]$extra}"""

    private fun queued(seen: String = "", taskId: String = TASK) = NewTaskReport(id, taskId, "Заменил кран", FieldResult("done", "123", null), listOf(photo), seen, 1_000L, 2_000L)

    @Test
    fun reportGoesByTaskUuidWithWhatWorkerSaw() {
        val stub = CoreStub(mapOf("POST /tasks/$TASK/reports" to (201 to report("uploading"))))
        val content = JSONObject(CoreTasks.seen(JSONObject(CoreStub.task("assigned"))))
        assertEquals(TASK, content.getString("taskId"))
        val saved = TaskReportsApi(ROOT) { stub.open(it) }.send("r-1", 41, "key", queued(content.getJSONObject("seen").toString()), sentAt = 3_000L)
        assertEquals("uploading", saved.state)
        // Бывшему исполнителю заявка не видна: ни поиска по номеру, ни чтения карточки перед отправкой нет.
        assertEquals(listOf("POST /tasks/$TASK/reports"), stub.paths())
        val body = JSONObject(stub.calls.single().text())
        assertEquals("key", stub.calls.single().getRequestProperty("Idempotency-Key"))
        assertEquals(listOf("1970-01-01T00:00:01Z", "1970-01-01T00:00:02Z", "1970-01-01T00:00:03Z"), listOf("performedAt", "composedAt", "sentAt").map(body::getString))
        assertEquals("5", body.getJSONObject("seen").getJSONObject("address").getString("premise"))
        assertEquals("Капает с потолка", body.getJSONObject("seen").getString("description"))
        assertTrue(body.getJSONObject("seen").isNull("workTypeId"))
        assertEquals(JSONArray(listOf(photo)).toString(), body.getJSONArray("photoIds").toString())
        assertFalse(body.has("expectedVersion"))
    }

    @Test
    fun photoGoesToReportNotToTask() {
        val stub = CoreStub(mapOf("PUT /task-reports/$id/photos/$photo" to (200 to report("submitted"))))
        val api = TaskReportsApi(ROOT) { stub.open(it) }
        assertEquals("submitted", api.sendPhoto("r-2", id, photo, "image/jpeg", byteArrayOf(1, 2)).state)
        assertEquals("image/jpeg", stub.calls.single().getRequestProperty("Content-Type"))
        assertThrows(IllegalArgumentException::class.java) { api.sendPhoto("r-2", id, photo, "image/webp", byteArrayOf(1)) }
    }

    @Test
    fun confirmSendsStampAndStableKey() {
        val stub = CoreStub(mapOf("POST /task-reports/$id/confirm" to (200 to report("awaiting_review"))))
        val api = TaskReportsApi(ROOT) { stub.open(it) }
        api.confirm("r-3", id, "stamp-1")
        api.confirm("r-3", id, "stamp-1")
        api.confirm("r-3", id, "stamp-1", "Прочистил сток")
        val keys = stub.calls.map { it.getRequestProperty("Idempotency-Key") }
        assertEquals(keys[0], keys[1])
        assertNotEquals(keys[0], keys[2])
        assertFalse(JSONObject(stub.calls[0].text()).has("otherWork"))
        assertEquals("Прочистил сток", JSONObject(stub.calls[2].text()).getString("otherWork"))
    }

    @Test
    fun readsChangesTimelineAndRights() {
        val extra = ""","holdReason":"content_changed","contentStamp":"s","currentWorkStarted":true,"changes":[{"field":"premise","from":"5","to":null}],
            "timeline":[{"event":"performed","at":"2026-12-23T05:00:00Z","clock":"phone"},{"event":"reassigned","at":"2026-12-23T06:00:00Z","clock":"server"}]"""
        val stub = CoreStub(mapOf("GET /task-reports/$id" to (200 to report("awaiting_worker", extra))))
        val read = TaskReportsApi(ROOT) { stub.open(it) }.get("r-4", id)
        assertEquals(listOf(TaskReportChange("premise", "5", "")), read.changes)
        assertEquals(listOf(true, false), read.timeline.map { it.byPhone })
        assertEquals(listOf(photo), read.photoIds)
        assertEquals(setOf("confirm"), read.allowed)
        assertTrue(read.currentWorkStarted && read.waiting)
    }

    @Test
    fun readsReportOfDisabledAuthorAndOlderAnswerWithoutIt() {
        val off = ""","holdReason":"author_off","authorOffAt":"2026-12-23T08:00:00Z""""
        assertEquals("", read(report("awaiting_review")).authorOffAt)
        assertEquals("", read(report("awaiting_review", ""","authorOffAt":null""")).authorOffAt)
        val read = read(report("awaiting_review", off))
        assertEquals("author_off" to "2026-12-23T08:00:00Z", read.holdReason to read.authorOffAt)
        assertEquals(1 to 2, read.photoIds.size to read.photosExpected)
    }

    @Test
    fun unknownCodesDoNotBreakTheList() {
        val strange = report("from_future", ""","holdReason":"from_future","newField":{"a":1}""").replace("[\"confirm\"]", "[\"confirm\",\"from_future\"]")
        val stub = CoreStub(mapOf("GET /task-reports" to (200 to """{"items":[$strange,${report("awaiting_review")}],"total":2}""")))
        val list = TaskReportsApi(ROOT) { stub.open(it) }.waiting("r-6")
        assertEquals(listOf("from_future", "awaiting_review"), list.map { it.state })
        assertEquals("from_future", list[0].holdReason)
        assertEquals(setOf("confirm", "from_future"), list[0].allowed)
        assertFalse(list[0].waiting)
    }

    private fun read(answer: String) = TaskReportsApi(ROOT) { CoreStub(mapOf("GET /task-reports/$id" to (200 to answer))).open(it) }.get("r-7", id)

    @Test
    fun olderCoreHasNoReports() {
        val api = TaskReportsApi(ROOT) { CoreStub(emptyMap()).open(it) }
        assertTrue(api.mine("r-5").isEmpty() && api.waiting("r-5").isEmpty())
    }
}
