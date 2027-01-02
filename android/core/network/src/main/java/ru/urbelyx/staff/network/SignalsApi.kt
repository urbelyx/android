package ru.urbelyx.staff.network

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.OffsetDateTime

/** Кому сообщили. [sentAt] — когда ушло на телефон; это доставка, а не «принял». */
data class SignalRecipient(val personId: String, val name: String, val reason: String, val notifiedAt: String, val sentAt: String)

/** Одна опасность (договор 0.44.0): у каждой свой номер. Название присылает ядро — новый вид появляется без новой сборки приложения. */
data class SignalDanger(val id: String, val title: String, val places: List<String> = emptyList(), /** Обращения об этой опасности. */ val taskIds: List<String> = emptyList()) {
    val text: String get() = if (places.isEmpty()) title else "$title (${places.joinToString("; ")})"

    companion object {
        fun fromJson(json: JSONObject): SignalDanger {
            val places = json.optJSONArray("places")
            return SignalDanger(json.optString("id"), json.optString("title"), (0 until (places?.length() ?: 0)).map { places!!.getString(it) },
                json.optJSONArray("reports").objects().mapNotNull { it.coreText("taskId") })
        }
    }
}

/**
 * Заявка идущего сигнала: принявший сигнал организует, а работу делает исполнитель. [assigned] без [assigneeName] — назначен, но заявка сотруднику не видна.
 * [away] — исполнитель сейчас отсутствует; причину ядро не сообщает.
 */
data class SignalWork(
    val taskId: String, val taskNumber: Long, val serviceName: String, val status: String, val assigned: Boolean, val assigneeName: String?,
    val away: Boolean, val startedAt: String?, val lastActionAt: String?,
)

/** Решение человека: какие опасности закончились и на каком основании. */
data class SignalVerdict(val dangers: List<String> = emptyList(), val basis: String = "")

/** Сигнал ядра (договор 0.37.0, `/signals`). Кому, когда и что можно нажать, решает ядро. */
data class StaffSignal(
    val id: String,
    val kind: String,
    /** О чём сигнал: отчёт, отключение. Для сигнала о заявке смотрите [taskNumber]. */
    val subjectId: String,
    val taskId: String,
    val taskNumber: Long?,
    val title: String,
    /** Пусто, если заявку сотрудник не видит: открывать её по сигналу нельзя. */
    val address: String,
    val serviceName: String,
    val state: String,
    val openedAt: String,
    val nextAt: String,
    val acceptedByName: String,
    val acceptedAt: String,
    val endedAt: String,
    val confirmed: Boolean,
    val reports: Int,
    val noDuty: Boolean,
    val unreached: Boolean,
    val handover: Boolean,
    val canAccept: Boolean,
    val canRelease: Boolean,
    val canConfirm: Boolean,
    val recipients: List<SignalRecipient>,
    /** Состав опасностей на карточке: ядро сверит его, когда их снимают. Пусто — опасностей нет. */
    val dangersVersion: String = "",
    /** Опасности, которые назвали и ещё не закончили, от самой опасной. */
    val dangers: List<SignalDanger> = emptyList(),
    /** Кто делает работу по сигналу; у закончившегося и у видов без заявки пусто. */
    val works: List<SignalWork> = emptyList(),
) {
    /**
     * Ключ последнего обращения к человеку: повтор того же сигнала — новый ключ, поэтому он звонит снова.
     * Время вызова совпадает с `calledAt` в самом уведомлении: каким бы путём человек ни узнал первым, второй не звонит.
     * Время отправки для этого не годится: до ответа Google его в списке нет, и один вызов получил бы два ключа.
     */
    fun alertKey(personId: String): String? {
        if (state != "open") return null
        val me = recipients.firstOrNull { it.personId == personId } ?: return null
        return signalMillis(me.notifiedAt)?.let { alertKeyOf(id, it) }
    }

    companion object {
        fun alertKeyOf(id: String, millis: Long) = "signal:$id:$millis"

        fun fromJson(json: JSONObject): StaffSignal {
            val accepted = json.optJSONObject("acceptedBy")
            return StaffSignal(
                id = json.getString("id"),
                kind = json.getString("kind"),
                subjectId = json.coreText("subjectId").orEmpty(),
                taskId = json.coreText("taskId").orEmpty(),
                taskNumber = json.optLong("taskNumber").takeIf { it > 0 },
                title = json.coreText("title").orEmpty(),
                address = json.coreText("addressText").orEmpty(),
                serviceName = json.coreText("serviceName").orEmpty(),
                state = json.optString("state"),
                openedAt = json.coreText("openedAt").orEmpty(),
                nextAt = json.coreText("nextAt").orEmpty(),
                acceptedByName = accepted?.coreText("name").orEmpty(),
                acceptedAt = json.coreText("acceptedAt").orEmpty(),
                endedAt = json.coreText("endedAt").orEmpty(),
                confirmed = json.optBoolean("confirmed"),
                reports = json.optInt("reports", 1),
                noDuty = json.optBoolean("noDuty"),
                unreached = json.optBoolean("unreached"),
                handover = json.optBoolean("handover"),
                canAccept = json.optBoolean("canAccept"),
                canRelease = json.optBoolean("canRelease"),
                canConfirm = json.optBoolean("canConfirm"),
                recipients = json.optJSONArray("recipients").objects().map {
                    SignalRecipient(it.optString("personId"), it.optString("name"), it.optString("reason"), it.coreText("notifiedAt").orEmpty(), it.coreText("sentAt").orEmpty())
                },
                dangersVersion = json.coreText("dangersVersion").orEmpty(),
                dangers = json.optJSONArray("dangers").objects().map(SignalDanger::fromJson),
                works = json.optJSONArray("works").objects().map {
                    SignalWork(it.optString("taskId"), it.optLong("taskNumber"), it.optString("serviceName"), it.optString("status"), it.optBoolean("assigned"),
                        it.optJSONObject("assignee")?.coreText("name"), it.optBoolean("away"), it.coreText("startedAt"), it.coreText("lastActionAt"))
                },
            )
        }
    }
}

/** Время ядра: и `…Z`, и `…+00:00`. */
fun signalMillis(value: String): Long? = runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()

data class SignalDigestItem(val number: Long, val title: String, val serviceName: String, val since: String, val waitingMinutes: Long, val responsible: List<String>)

data class SignalDigestPart(val total: Int, val items: List<SignalDigestItem>)

/** Сводка для директора на сейчас. */
data class SignalDigest(val unanswered: SignalDigestPart, val overdue: SignalDigestPart, val reviews: SignalDigestPart) {
    companion object {
        fun fromJson(json: JSONObject): SignalDigest {
            fun part(name: String) = SignalDigestPart(json.optInt("${name}Total"), json.optJSONArray(name).objects().map {
                SignalDigestItem(it.optLong("number"), it.optString("title"), it.optString("serviceName"), it.optString("since"), it.optLong("waitingMinutes"),
                    it.optJSONArray("responsible").objects().map { person -> person.optString("name") })
            })
            return SignalDigest(part("unanswered"), part("overdue"), part("reviews"))
        }
    }
}

/** Что можно сделать с сигналом: [path] — последняя часть адреса в договоре. */
enum class SignalAction(val path: String) { ACCEPT("accept"), RELEASE("release"), CONFIRM("confirm"), DISMISS("dismiss"), RESOLVE("resolve") }

class SignalsApi(
    baseUrl: String,
    appVersionName: String = "0.0.0",
    onAppUpdate: ((StaffAppUpdate) -> Unit)? = null,
    openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val http = CoreHttp(baseUrl, appVersionName, onAppUpdate, openConnection)
    private val tasks = CoreTasks(http)

    /** Где человек получатель или уже принял. */
    fun mine(token: String): List<StaffSignal> = list(token, "scope=mine")
    /** Все открытые по его праву видеть заявки. */
    fun all(token: String): List<StaffSignal> = list(token, "scope=all")
    fun ended(token: String): List<StaffSignal> = list(token, "scope=all&state=ended")
    fun ofTask(token: String, number: Long): List<StaffSignal> = list(token, "scope=all&taskId=${tasks.ref(token, number).id}")

    fun digest(token: String): SignalDigest = SignalDigest.fromJson(http.json("GET", "/signals/digest", token))

    /**
     * [seen] — [StaffSignal.dangersVersion] с карточки человека: опасность назвали снова, объединили или разделили — ядро откажет, а не закончит аварию вслепую.
     * Для конца аварии уходит всегда, даже пустым. [verdict] — какие опасности закончились и почему; об остальных сигнал продолжится.
     */
    fun act(token: String, id: String, action: SignalAction, key: String, seen: String = "", verdict: SignalVerdict = SignalVerdict()): StaffSignal {
        val body = JSONObject()
        if (action == SignalAction.DISMISS || action == SignalAction.RESOLVE) {
            body.put("dangersVersion", seen.ifBlank { JSONObject.NULL })
            body.put("basis", verdict.basis)
            if (verdict.dangers.isNotEmpty()) body.put("dangers", JSONArray(verdict.dangers))
        }
        return StaffSignal.fromJson(http.json("POST", "/signals/${CoreHttp.q(id)}/${action.path}", token, body, key))
    }

    /** Ядро старее 0.37.0 отвечает 404 — сигналов просто нет. */
    private fun list(token: String, query: String): List<StaffSignal> = try {
        http.json("GET", "/signals?$query", token).optJSONArray("items").objects().map(StaffSignal::fromJson)
    } catch (error: WorkerApiException) { if (error.status == 404) emptyList() else throw error }
}
