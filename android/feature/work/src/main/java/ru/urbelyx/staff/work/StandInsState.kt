package ru.urbelyx.staff.work

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.network.DutyPerson
import ru.urbelyx.staff.network.ServiceDuty
import ru.urbelyx.staff.network.ServiceStandIns
import ru.urbelyx.staff.network.StaffMember
import ru.urbelyx.staff.network.StaffMobileApi
import ru.urbelyx.staff.network.StandInFields
import ru.urbelyx.staff.network.StandInPower
import ru.urbelyx.staff.network.StandInRow
import ru.urbelyx.staff.network.WorkerApiException

/** Откуда «Замещения» берут данные; в проверках подменяется. */
internal interface StandInsSource {
    fun services(): List<ServiceDuty>
    fun card(serviceId: String): ServiceStandIns
    fun create(serviceId: String, fields: StandInFields)
    fun end(serviceId: String, id: String, reason: String)
    fun setOrder(serviceId: String, personIds: List<String>, reason: String)
    fun powers(): List<StandInRow>
    fun people(): List<StaffMember>
    fun givePower(fields: StandInFields, serviceId: String?, toDeputy: Boolean)
    fun endPower(id: String, reason: String)
}

internal class CoreStandInsSource(private val api: StaffMobileApi, private val token: String) : StandInsSource {
    override fun services() = api.serviceDuties(token)
    override fun card(serviceId: String) = api.serviceStandIns(token, serviceId)
    override fun create(serviceId: String, fields: StandInFields) = api.createStandIn(token, serviceId, fields)
    override fun end(serviceId: String, id: String, reason: String) = api.endStandIn(token, serviceId, id, reason)
    override fun setOrder(serviceId: String, personIds: List<String>, reason: String) = api.setDeputyOrder(token, serviceId, personIds, reason)
    override fun powers() = api.outagePowers(token)
    override fun people() = api.staffMembers(token)
    override fun givePower(fields: StandInFields, serviceId: String?, toDeputy: Boolean) = api.giveOutagePower(token, fields, serviceId, toDeputy)
    override fun endPower(id: String, reason: String) = api.endOutagePower(token, id, reason)
}

/** Слова раздела — как в панели. */
internal object StandInTexts {
    const val DEPUTY = "deputy"
    const val ACCEPTANCE = "acceptance"
    const val REASON_MAX = 200
    /** Вся организация в выборе «Где»: у службы здесь её номер. */
    const val ORG = "org"
    val KINDS = listOf(DEPUTY to "Заместитель начальника", ACCEPTANCE to "Приёмка работ мастеру")
    val POWERS = listOf("outage_register" to "Регистрировать", "outage_confirm" to "Подтверждать и менять сроки", "outage_close" to "Отмечать восстановление", "notice_publish" to "Публиковать объявления жителям")

    fun kind(code: String) = when (code) { DEPUTY -> "заместитель"; ACCEPTANCE -> "приёмка работ"; else -> POWERS.firstOrNull { it.first == code }?.second ?: code }

    /** «Иванов (отпуск), Петров (по порядку)». */
    fun names(list: List<DutyPerson>, none: String): String = list.joinToString(", ") { p ->
        val why = listOfNotNull(if (p.available) null else if (p.reason == "offline") "не на связи" else JournalTexts.ABSENCE[p.reason]?.lowercase() ?: "отсутствует", "по порядку".takeIf { p.automatic })
        p.name + if (why.isEmpty()) "" else " (${why.joinToString(", ")})"
    }.ifEmpty { none }

    fun state(row: StandInRow): String = when { row.endedAt != null -> "Прекращено"; row.state == "active" -> "Действует"; row.state == "planned" -> "Ещё не началось"; else -> "Закончилось" }

    /** Конец в ядре — начало следующего дня: последний день на сутки раньше. Прекратили досрочно — день прекращения. */
    fun term(row: StandInRow): String {
        val last = row.endedAt ?: row.endsAt?.let { end -> runCatching { java.time.Instant.parse(end).minusMillis(1).toString() }.getOrDefault(end) }
        return "с ${panelDay(row.startsAt)}" + if (last != null) " по ${panelDay(last)}" else ", бессрочно"
    }

    /** Кого можно предложить. Начальнику — только утверждённый список, себя — никому, приёмку — только мастеру. */
    fun candidates(card: ServiceStandIns, serviceId: String, kind: String, power: StandInPower): List<Pair<String, String>> {
        val me = card.people.filter { it.me }.map { it.id }.toSet()
        if (power != StandInPower.FULL) return card.order.filter { it.first !in me }
        val fit = if (kind == ACCEPTANCE) setOf("master") else setOf("worker", "master")
        return card.people.filter { !it.me && it.positions[serviceId] in fit }.map { it.id to it.name }
    }
}

/** Набранное назначение. Дни — «2030-01-02»; [from] пусто — с сегодняшнего дня, [to] пусто — бессрочно. [where] и [kinds] — только для полномочий. */
internal data class StandInDraft(
    val service: String, val kind: String = StandInTexts.DEPUTY, val person: String = "", val from: String = "", val to: String = "", val reason: String = "",
    val where: String = "", val kinds: Set<String> = emptySet(), val toDeputy: Boolean = false,
) {
    val wrongDates: Boolean get() = to.isNotEmpty() && to < from.ifEmpty { today() }

    fun fields(kind: String = this.kind) = StandInFields(person, kind,
        // Сегодня — значит «сейчас»: задним числом ядро назначать не даёт. Последний день входит целиком.
        from.takeIf { it > today() }?.let { JournalTexts.start(it, after = false) }, to.takeIf { it.isNotEmpty() }?.let { JournalTexts.start(it, after = true) }, reason.trim())

    fun toJson(): JSONObject = JSONObject().put("service", service).put("kind", kind).put("person", person).put("from", from).put("to", to).put("reason", reason)
        .put("where", where).put("kinds", JSONArray(kinds)).put("toDeputy", toDeputy)

    companion object {
        /** Форма полномочия: она одна на раздел, а не на службу. */
        const val POWER = "power"

        fun today(): String = StaffLanguage.clock().atZone(ZoneId.systemDefault()).toLocalDate().toString()

        fun from(json: JSONObject): StandInDraft {
            val kinds = json.getJSONArray("kinds")
            return StandInDraft(json.getString("service"), json.getString("kind"), json.getString("person"), json.getString("from"), json.getString("to"), json.getString("reason"),
                json.getString("where"), (0 until kinds.length()).map { kinds.getString(it) }.toSet(), json.getBoolean("toDeputy"))
        }
    }
}

/** Набранный порядок замещения службы: номера по порядку. */
internal data class OrderDraft(val service: String, val ids: List<String>, val reason: String = "")

internal enum class StandInsTab(val title: String) { SERVICES("Службы"), POWERS("Полномочия по отключениям") }

@Stable
internal class StandInsState {
    var tab by mutableStateOf(StandInsTab.SERVICES)
    val services = Loaded<List<ServiceDuty>>()
    val powers = Loaded<List<StandInRow>>()
    val people = Loaded<List<StaffMember>>()
    val scroll = LazyListState()
    var drafts by mutableStateOf<Map<String, StandInDraft>>(emptyMap()); private set
    var order by mutableStateOf<OrderDraft?>(null); private set
    /** Растёт после каждого назначения: карточка и список перечитываются. */
    var changes by mutableStateOf(0); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null); private set

    fun draft(key: String): StandInDraft = drafts[key] ?: StandInDraft(key)
    fun edit(key: String, change: StandInDraft.() -> StandInDraft) { if (!busy) { drafts = drafts + (key to draft(key).change()); error = null } }
    fun dropDraft(key: String) { drafts = drafts - key }

    /** Начатый порядок той же службы продолжается. */
    fun startOrder(service: String, ids: List<String>) { if (order?.service != service) order = OrderDraft(service, ids); forgetMessage() }
    fun editOrder(change: OrderDraft.() -> OrderDraft) { if (!busy) { order = order?.change(); error = null } }
    fun dropOrder() { order = null }

    fun forgetMessage() { error = null; notice = null }
    fun say(text: String) { notice = text }

    /** Назначить или прекратить. true — прошло. Второе нажатие, пока идёт первое, ничего не делает. */
    suspend fun send(signedOut: (Exception) -> Unit, call: () -> Unit): Boolean {
        if (busy) return false
        busy = true; forgetMessage()
        try {
            askServer(call)
            changes++
            return true
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: WorkerApiException) {
            // 409: записи уже изменил кто-то другой, поэтому показанный список устарел.
            if (failure.status == 409) changes++
            if (failure.status == 401) signedOut(failure) else error = failure.message
        } catch (_: IOException) {
            // Ответ мог потеряться уже после записи: список перечитываем, чтобы человек увидел, как есть.
            changes++
            error = "Сервер не ответил. Набранное на месте. Проверьте список: назначение могло пройти."
        } finally { busy = false }
        return false
    }

    fun forget() { services.clear(); powers.clear(); people.clear(); forgetMessage() }
    fun clear() { forget(); tab = StandInsTab.SERVICES; drafts = emptyMap(); order = null }

    fun look(): Any = listOf(tab, services.value, services.error, powers.value?.map { it.id to it.state }, powers.error, error, notice)

    fun toJson(): JSONObject = JSONObject().put("tab", tab.name).put("drafts", JSONArray(drafts.values.map { it.toJson() }))
        .put("order", order?.let { JSONObject().put("service", it.service).put("ids", JSONArray(it.ids)).put("reason", it.reason) } ?: JSONObject.NULL)

    fun restore(json: JSONObject) {
        tab = StandInsTab.valueOf(json.getString("tab"))
        val saved = json.getJSONArray("drafts")
        drafts = (0 until saved.length()).map { StandInDraft.from(saved.getJSONObject(it)) }.associateBy { it.service }
        order = json.optJSONObject("order")?.let { o -> val ids = o.getJSONArray("ids"); OrderDraft(o.getString("service"), (0 until ids.length()).map { ids.getString(it) }, o.getString("reason")) }
    }
}
