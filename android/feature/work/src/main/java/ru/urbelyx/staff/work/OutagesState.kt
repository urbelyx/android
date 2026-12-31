package ru.urbelyx.staff.work

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.LinkRefusal
import ru.urbelyx.staff.network.Outage
import ru.urbelyx.staff.network.OutageEvent
import ru.urbelyx.staff.network.OutageExistsException
import ru.urbelyx.staff.network.OutageFields
import ru.urbelyx.staff.network.OutageNotice
import ru.urbelyx.staff.network.OutagePage
import ru.urbelyx.staff.network.OutageReport
import ru.urbelyx.staff.network.OutageView
import ru.urbelyx.staff.network.PlaceInput
import ru.urbelyx.staff.network.StaffMobileApi
import ru.urbelyx.staff.network.WorkerApiException
import java.io.IOException
import java.time.Instant
import java.util.UUID

/** Откуда «Отключения» берут данные; в проверках подменяется. */
internal interface OutagesSource {
    fun list(view: OutageView, cursor: String?): OutagePage
    fun get(id: String): Outage
    fun history(id: String): List<OutageEvent>
    fun create(fields: OutageFields): Outage
    fun update(id: String, version: Int, fields: OutageFields): Outage
    fun addPlaces(seen: Outage, places: List<PlaceInput>): Outage
    fun confirm(seen: Outage): Outage
    fun terms(seen: Outage, reason: String?, startAt: String?, endAt: String?, note: String): Outage
    fun restore(seen: Outage, places: List<PlaceInput>?, at: String?, note: String): Outage
    fun cancel(seen: Outage, reason: String): Outage
    fun reports(id: String): List<OutageReport>
    fun link(id: String, reports: List<OutageReport>, note: String?): List<LinkRefusal>
    fun repair(report: OutageReport, key: String)
    fun notices(): List<OutageNotice>
    fun services(): List<HandoverService>
    fun houses(query: String): List<HouseChoice>
}

internal class CoreOutagesSource(private val api: StaffMobileApi, private val token: String) : OutagesSource {
    override fun list(view: OutageView, cursor: String?) = api.outages(token, view, cursor)
    override fun get(id: String) = api.outage(token, id)
    override fun history(id: String) = api.outageHistory(token, id)
    override fun create(fields: OutageFields) = api.createOutage(token, fields)
    override fun update(id: String, version: Int, fields: OutageFields) = api.updateOutage(token, id, version, fields)
    override fun addPlaces(seen: Outage, places: List<PlaceInput>) = api.addOutagePlaces(token, seen, places)
    override fun confirm(seen: Outage) = api.confirmOutage(token, seen)
    override fun terms(seen: Outage, reason: String?, startAt: String?, endAt: String?, note: String) = api.changeOutageTerms(token, seen, reason, startAt, endAt, note)
    override fun restore(seen: Outage, places: List<PlaceInput>?, at: String?, note: String) = api.restoreOutage(token, seen, places, at, note)
    override fun cancel(seen: Outage, reason: String) = api.cancelOutage(token, seen, reason)
    override fun reports(id: String) = api.outageReports(token, id)
    override fun link(id: String, reports: List<OutageReport>, note: String?) = api.linkOutageReports(token, id, reports, note)
    override fun repair(report: OutageReport, key: String) = api.repairOutageReport(token, report, key)
    override fun notices() = api.outageNotices(token)
    override fun services() = api.outageServices(token)
    override fun houses(query: String) = api.findHouses(token, query)
}

/** Дом, набранный в форме. Пустые подъезды и стояки — весь дом. */
internal data class PickedPlace(val houseId: String, val address: String, val entrances: String = "", val risers: String = "") {
    fun toInput() = PlaceInput(houseId, OutageTexts.words(entrances), OutageTexts.words(risers))
}

internal fun List<PickedPlace>.toJson() = JSONArray(map { JSONObject().put("h", it.houseId).put("a", it.address).put("e", it.entrances).put("r", it.risers) })
internal fun placesFrom(saved: JSONArray): List<PickedPlace> =
    (0 until saved.length()).map { saved.getJSONObject(it) }.map { PickedPlace(it.getString("h"), it.getString("a"), it.optString("e"), it.optString("r")) }

/** Набранное отключение. [editId] — исправляем готовую запись версии [version], иначе заводим новую; [notice] — по сообщению СТЭК. */
internal data class OutageDraft(
    val editId: String? = null, val version: Int = 0, val notice: String? = null, val noticeText: String = "",
    val resource: String = "", val kind: String = "emergency", val reason: String = "", val source: String = "dispatcher", val note: String = "", val service: String = "",
    val from: String = "", val to: String = "", val places: List<PickedPlace> = emptyList(),
) {
    /** Под этим именем форма живёт: новая, по сообщению СТЭК и исправление каждой записи — отдельно. */
    val key: String get() = editId ?: notice ?: NEW

    val missing: List<String> get() = buildList {
        if (resource.isEmpty()) add("что отключено")
        if (places.isEmpty()) add("дом")
        if (reason.isBlank()) add("причина")
        if (from.isEmpty()) add("когда началось")
    }

    fun fields() = OutageFields(resource, kind, reason, source, note, service.ifEmpty { null }, from, to.ifEmpty { null }, places.map { it.toInput() }, notice)

    fun toJson(): JSONObject = JSONObject().put("editId", editId ?: "").put("version", version).put("notice", notice ?: "").put("noticeText", noticeText).put("resource", resource).put("kind", kind)
        .put("reason", reason).put("source", source).put("note", note).put("service", service).put("from", from).put("to", to).put("places", places.toJson())

    companion object {
        const val NEW = "new"

        fun new(now: Instant) = OutageDraft(from = now.toString())

        fun of(notice: OutageNotice) = OutageDraft(notice = notice.id, noticeText = "Из СТЭК, ${panelMoment(notice.receivedAt)}: ${notice.text ?: notice.title}", kind = "planned", source = "accounting",
            places = listOfNotNull(notice.houseId?.let { PickedPlace(it, notice.address) }))

        fun of(o: Outage) = OutageDraft(editId = o.id, version = o.version, resource = o.resource, kind = o.kind, reason = o.reason, source = o.sourceKind, note = o.sourceNote.orEmpty(), service = o.serviceId,
            from = (if (o.kind == "planned") o.plannedStartAt else o.actualStartAt).orEmpty(), to = o.plannedEndAt.orEmpty(),
            places = o.places.groupBy { it.houseId }.values.map { own ->
                fun names(part: String) = own.filter { it.part == part }.mapNotNull { it.name }.joinToString(", ")
                PickedPlace(own.first().houseId, own.first().address, names("entrance"), names("riser"))
            })

        fun from(json: JSONObject) = OutageDraft(json.getString("editId").ifEmpty { null }, json.getInt("version"), json.getString("notice").ifEmpty { null }, json.getString("noticeText"),
            json.getString("resource"), json.getString("kind"), json.getString("reason"), json.getString("source"), json.getString("note"), json.getString("service"),
            json.getString("from"), json.getString("to"), placesFrom(json.getJSONArray("places")))
    }
}

internal enum class OutageActKind { RESTORE, TERMS, ADD, CANCEL }

/** Начатое действие с записью [id]. Пустое (null) — человек не трогал: чужое новое значение не затрём. */
internal data class OutageAct(
    val id: String, val kind: OutageActKind, val off: Set<String> = emptySet(), val places: List<PickedPlace> = emptyList(),
    val at: String? = null, val reason: String? = null, val startAt: String? = null, val endAt: String? = null, val note: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("kind", kind.name).put("off", JSONArray(off)).put("places", places.toJson()).put("note", note)
        .putOpt("at", at).putOpt("reason", reason).putOpt("startAt", startAt).putOpt("endAt", endAt)

    companion object {
        fun from(json: JSONObject): OutageAct {
            fun text(name: String) = if (json.has(name)) json.getString(name) else null
            val off = json.getJSONArray("off")
            return OutageAct(json.getString("id"), OutageActKind.valueOf(json.getString("kind")), (0 until off.length()).map { off.getString(it) }.toSet(), placesFrom(json.getJSONArray("places")),
                text("at"), text("reason"), text("startAt"), text("endAt"), json.getString("note"))
        }
    }
}

/** Что уйдёт в «Восстановлено». [places] = null — восстановлено везде; пусто — ничего не отмечено. */
internal fun restoredPlaces(o: Outage, act: OutageAct): List<PlaceInput>? {
    val open = o.places.filter { it.confirmed && it.restoredAt == null }
    val chosen = open.filter { it.id !in act.off }
    val inside = act.places.filter { part -> part.toInput().let { it.entrances.isNotEmpty() || it.risers.isNotEmpty() } && open.any { it.houseId == part.houseId && it.part == "house" && it.id in act.off } }
    if (open.isNotEmpty() && chosen.size == open.size && o.places.all { it.confirmed }) return null
    return OutageTexts.toInput(chosen) + inside.map { it.toInput() }
}

internal const val OUTAGE_STALE = "Запись только что изменил другой сотрудник. Ниже она такая, как сейчас. Проверьте и повторите."

/** Вкладка списка, набранная форма и одно действие за раз. */
@Stable
internal class OutagesState {
    var view by mutableStateOf<OutageView?>(OutageView.ACTIVE)
    val list = Loaded<Found<OutagePage>>()
    val notices = Loaded<List<OutageNotice>>()
    val services = Loaded<List<HandoverService>>()
    val scroll = LazyListState()
    var drafts by mutableStateOf<Map<String, OutageDraft>>(emptyMap()); private set
    var act by mutableStateOf<OutageAct?>(null); private set
    var existing by mutableStateOf<List<Outage>>(emptyList()); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null); private set
    /** Кого ядро не связало и почему, по номеру заявки, и какой её версию видел сотрудник. */
    var refusals by mutableStateOf<Map<String, Pair<LinkRefusal, Int>>>(emptyMap()); private set
    private var pages = 1
    /** Ключи отправок «На ремонт» без ответа: повтор не выполнится дважды. */
    private val unanswered = mutableMapOf<String, String>()

    fun show(next: OutageView?) { if (view != next) { view = next; pages = 1 }; forgetMessage() }

    fun edit(key: String, change: OutageDraft.() -> OutageDraft) {
        val draft = drafts[key] ?: return
        if (!busy) { drafts = drafts + (key to draft.change()); error = null; existing = emptyList() }
    }

    /** Открыть форму. Начатая раньше продолжается, если запись с тех пор не изменилась. Ответ — имя формы. */
    fun startDraft(next: OutageDraft): String {
        if (drafts[next.key]?.version != next.version) drafts = drafts + (next.key to next)
        forgetMessage()
        return next.key
    }

    fun dropDraft(key: String) { drafts = drafts - key }

    /** Начать действие с записью; начатое раньше такое же продолжается. */
    fun startAct(next: OutageAct) { if (act?.id != next.id || act?.kind != next.kind || next.places.isNotEmpty()) act = next; forgetMessage() }
    fun editAct(change: OutageAct.() -> OutageAct) { if (!busy) { act = act?.change(); error = null } }
    fun dropAct() { act = null }
    fun forgetMessage() { error = null; notice = null; existing = emptyList(); refusals = emptyMap() }

    /** Первые [pages] страниц вкладки одним списком: при обновлении показанное раньше не пропадает. */
    suspend fun load(source: OutagesSource, refresh: Int, signedOut: (Exception) -> Unit, quiet: Boolean = false) {
        val asked = view ?: return
        val wanted = pages
        list.load(signedOut, listOf(asked, refresh), quiet) {
            var page = source.list(asked, null)
            var items = page.items
            for (n in 1 until wanted) {
                page = source.list(asked, page.nextCursor ?: break)
                items = items + page.items
            }
            Found(asked.code, page.copy(items = items.distinctBy { it.id }))
        }
    }

    suspend fun more(source: OutagesSource, refresh: Int, signedOut: (Exception) -> Unit) { pages++; load(source, refresh, signedOut) }

    /** Действие над записью. Ответ — свежая запись; null — не вышло, причина в [error]. [onStale] — запись успели изменить. */
    suspend fun send(signedOut: (Exception) -> Unit, done: (Outage) -> String, onStale: suspend () -> Unit = {}, call: () -> Outage): Outage? =
        run(signedOut, onStale) { withContext(Dispatchers.IO) { call() }.also { notice = done(it) } }

    /** Связать обращения. Пропущенные остаются в списке с причиной. */
    suspend fun link(source: OutagesSource, id: String, reports: List<OutageReport>, note: String?, signedOut: (Exception) -> Unit): Boolean = run(signedOut) {
        val skipped = withContext(Dispatchers.IO) { source.link(id, reports, note) }
        refusals = refusals - reports.map { it.taskId }.toSet() + skipped.associate { no -> no.taskId to (no to reports.first { it.taskId == no.taskId }.version) }
        val linked = reports.size - skipped.size
        if (linked > 0) notice = "Связано с отключением: ${OutageTexts.reports(linked)}."
        true
    } ?: false

    suspend fun repair(source: OutagesSource, report: OutageReport, signedOut: (Exception) -> Unit): Boolean {
        val press = "${report.taskId}:${report.version}"
        val key = unanswered.getOrPut(press) { UUID.randomUUID().toString() }
        return run(signedOut) {
            try { withContext(Dispatchers.IO) { source.repair(report, key) }; unanswered.remove(press) } catch (refused: WorkerApiException) { if (refused.status < 500) unanswered.remove(press); throw refused }
            notice = "Заявка №${report.number} отправлена на ремонт."
            true
        } ?: false
    }

    private suspend fun <T> run(signedOut: (Exception) -> Unit, onStale: suspend () -> Unit = {}, call: suspend () -> T): T? {
        if (busy) return null
        busy = true; error = null; notice = null; existing = emptyList()
        try {
            return call()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: OutageExistsException) {
            existing = failure.existing
            error = "Такое отключение уже зарегистрировано. Вторую запись делать не нужно, дополните эту."
        } catch (failure: WorkerApiException) {
            when {
                failure.status == 401 -> signedOut(failure)
                failure.code == LinkRefusal.STALE -> { error = OUTAGE_STALE; onStale() }
                else -> error = failure.message
            }
        } catch (_: IOException) {
            error = "Сервер не ответил. Набранное на месте. Обновите и проверьте, прошло ли действие, потом повторите."
        } finally { busy = false }
        return null
    }

    fun forget() { list.clear(); notices.clear(); services.clear(); pages = 1; forgetMessage() }
    fun clear() { forget(); drafts = emptyMap(); act = null; view = OutageView.ACTIVE; unanswered.clear() }

    fun look(): Any = listOf(view, list.value?.result?.items?.map { it.id }, list.error, notices.value?.map { it.id }, notices.error, error, notice, existing.map { it.id }, refusals.keys)
}
