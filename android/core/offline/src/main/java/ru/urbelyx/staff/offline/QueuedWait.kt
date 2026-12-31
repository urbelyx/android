package ru.urbelyx.staff.offline

import org.json.JSONObject
import ru.urbelyx.staff.network.WorkerApplication

/** «Отложить» или «Продолжить», которое ждёт связи. [was] — чего заявка ждала на экране: сменили без нас — решать заново человеку. */
internal data class QueuedWait(val reason: String, val until: String, val note: String, val label: String, val was: String) {
    fun encode(): String = JSONObject().put("reason", reason).put("until", until).put("note", note).put("label", label).put("was", was).toString()

    /** Работу могли начать самим же телефоном шагом раньше, поэтому сверяем не статус, а можно ли откладывать вообще и то же ли ожидание. */
    fun stillFits(app: WorkerApplication): Boolean =
        app.status in setOf("new", "in_progress", "needs_clarification") && app.wait?.let { "${it.reason}:${it.until}" }.orEmpty().let { now ->
            // «Продолжить», а заявка уже не ждёт: день пришёл сам, ядро ответит тем же.
            now == was || reason.isEmpty() && now.isEmpty()
        }

    companion object {
        fun decode(payload: String): QueuedWait? = runCatching {
            JSONObject(payload).let { QueuedWait(it.getString("reason"), it.getString("until"), it.getString("note"), it.getString("label"), it.getString("was")) }
        }.getOrNull()
    }
}
