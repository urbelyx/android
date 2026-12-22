package ru.urbelyx.staff.network

import org.json.JSONObject

/** Сообщение переписки по заявке. `callRequest` — житель просит связаться, текста может не быть. */
data class ResidentMessage(
    val id: String, val fromResident: Boolean, val callRequest: Boolean, val text: String, val authorName: String,
    val createdAt: String, val photoIds: List<String>,
)

/** Переписка с жителем по заявке из чата: сообщения, фото, оценка. `waiting` — житель написал, ему ещё не ответили. */
data class ResidentTalk(val waiting: Boolean, val messages: List<ResidentMessage>, val score: Int?, val scoreComment: String) {
    val isEmpty: Boolean get() = messages.isEmpty() && score == null
}

/** Договор 0.32.0, `/tasks/{id}/resident-messages`. Ядро старше отвечает 404 — переписки просто нет. */
internal class CoreResidentTalk(private val http: CoreHttp, private val tasks: CoreTasks) {
    fun load(token: String, number: Long): ResidentTalk? {
        val json = try {
            http.json("GET", path(token, number), token)
        } catch (error: WorkerApiException) {
            if (error.status == 404) return null else throw error
        }
        val rating = json.optJSONObject("rating")
        return ResidentTalk(
            waiting = json.optBoolean("waiting"),
            messages = json.optJSONArray("items").objects().map(::message),
            score = rating?.optInt("score"),
            scoreComment = rating?.coreText("comment").orEmpty(),
        ).takeUnless { it.isEmpty }
    }

    fun photo(token: String, number: Long, photoId: String, small: Boolean): ByteArray =
        http.bytes("${path(token, number)}/photos/${CoreHttp.q(photoId)}" + if (small) "?size=small" else "", token)

    fun markRead(token: String, number: Long) { http.json("POST", "${path(token, number)}/read", token) }

    private fun path(token: String, number: Long) = "/tasks/${tasks.ref(token, number).id}/resident-messages"

    private fun message(row: JSONObject) = ResidentMessage(
        id = row.getString("id"), fromResident = row.optString("from") == "resident", callRequest = row.optString("kind") == "call_request",
        text = row.coreText("text").orEmpty(), authorName = row.coreText("authorName").orEmpty(), createdAt = row.optString("createdAt"),
        photoIds = row.optJSONArray("photos").objects().map { it.getString("id") },
    )
}
