package ru.urbelyx.staff.work

import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.LinkRefusal
import ru.urbelyx.staff.network.Outage
import ru.urbelyx.staff.network.OutageCan
import ru.urbelyx.staff.network.OutageChange
import ru.urbelyx.staff.network.OutageEvent
import ru.urbelyx.staff.network.OutageFields
import ru.urbelyx.staff.network.OutageNotice
import ru.urbelyx.staff.network.OutagePage
import ru.urbelyx.staff.network.OutagePlace
import ru.urbelyx.staff.network.OutageReport
import ru.urbelyx.staff.network.OutageView
import ru.urbelyx.staff.network.PlaceInput
import ru.urbelyx.staff.network.StaffModule

internal val allCan = OutageCan(edit = false, supplement = true, confirm = false, terms = true, restore = true, cancel = true)

/** Выдуманное отключение воды в двух домах. */
internal fun outage(id: String = "o1", version: Int = 3, state: String = "confirmed", can: OutageCan = allCan, overdue: Boolean = false, places: List<OutagePlace> = listOf(
    OutagePlace("p1", "h1", "ул. Учебная, 15", "house", null, true, null), OutagePlace("p2", "h2", "ул. Учебная, 17", "entrance", "2", true, null))) = Outage(
    id, version, "cold_water", "emergency", state, "Порыв трубы во дворе", "dispatcher", "мастер участка", "s1", "ЖЭУ-1", null, "2030-01-02T05:00:00Z", "2030-01-02T15:00:00Z", null,
    active = state == "confirmed", overdue = overdue, places = places, toCheck = 2, linked = 1, cancelReason = null, can = can,
)

/** Записывает запросы. */
internal class FakeOutages : OutagesSource {
    val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
    @Volatile var fail: Exception? = null
    @Volatile var current = outage()
    @Volatile var refuse: List<LinkRefusal> = emptyList()
    @Volatile var created: OutageFields? = null

    private fun <T> read(what: String, value: () -> T): T { asked += what; return value() }
    /** Отказ касается только действий: чтение после него должно пройти. */
    private fun act(what: String, next: () -> Outage = { current }): Outage { asked += what; fail?.let { throw it }; current = next(); return current }

    override fun list(view: OutageView, cursor: String?) = read("list ${view.code} $cursor") {
        when {
            view == OutageView.FINISHED -> OutagePage(emptyList(), null, 2, 1, 0)
            cursor == null -> OutagePage(listOf(current, outage("o2", overdue = true)), "next", 2, 1, 0)
            else -> OutagePage(listOf(outage("o3")), null, 2, 1, 0)
        }
    }
    override fun get(id: String) = read("get $id") { if (id == current.id) current else outage(id) }
    override fun history(id: String) = read("history $id") {
        listOf(OutageEvent("2030-01-02T05:10:00Z", "registered", "Диспетчер Пример", listOf("ул. Учебная, 15"), emptyList(), null),
            OutageEvent("2030-01-02T06:10:00Z", "terms", null, emptyList(), listOf(OutageChange("plannedEndAt", null, "2030-01-02T15:00:00Z")), "ждём технику"))
    }
    override fun create(fields: OutageFields) = act("create") { created = fields; outage("o9", 1, "draft") }
    override fun update(id: String, version: Int, fields: OutageFields) = act("update $id $version") { created = fields; current.copy(version = version + 1) }
    override fun addPlaces(seen: Outage, places: List<PlaceInput>) = act("add ${seen.version} $places") { current.copy(version = seen.version + 1) }
    override fun confirm(seen: Outage) = act("confirm ${seen.version}") { current.copy(version = seen.version + 1, state = "confirmed", can = allCan) }
    override fun terms(seen: Outage, reason: String?, startAt: String?, endAt: String?, note: String) = act("terms $reason $startAt $endAt $note") { current.copy(version = seen.version + 1) }
    override fun restore(seen: Outage, places: List<PlaceInput>?, at: String?, note: String) = act("restore $places $at") { current.copy(version = seen.version + 1, state = if (places == null) "finished" else "confirmed") }
    override fun cancel(seen: Outage, reason: String) = act("cancel $reason") { current.copy(version = seen.version + 1, state = "cancelled") }
    override fun reports(id: String) = read("reports $id") {
        listOf(OutageReport("t1", 41, 2, "2030-01-02T05:30:00Z", "ул. Учебная, 15, кв. 12", "Нет холодной воды", false), OutageReport("t2", 42, 5, "2030-01-02T05:40:00Z", "ул. Учебная, 17, кв. 3", "Вода еле идёт", true))
    }
    override fun link(id: String, reports: List<OutageReport>, note: String?) = read("link ${reports.map { it.taskId }} $note") { fail?.let { throw it }; refuse }
    override fun repair(report: OutageReport, key: String) = read("repair ${report.taskId} $key") { fail?.let { throw it }; Unit }
    override fun notices() = read("notices") { listOf(OutageNotice("n1", "h1", "ул. Учебная, 15", "Плановые работы", "Замена задвижки, без воды с 9 до 15", "2030-01-01T08:00:00Z")) }
    override fun services() = read("services") { listOf(HandoverService("s1", "ЖЭУ-1"), HandoverService("s2", "Аварийная служба")) }
    override fun houses(query: String) = read("houses $query") { listOf(HouseChoice("h1", "ул. Учебная, 15"), HouseChoice("h3", "ул. Учебная, 19")) }
}

internal val outageRights = setOf("outages.read", "outages.register", "outages.notices", "outages.link", "outages.repair")
internal val outagesModules = listOf(StaffModule("outages", 1, outageRights, title = "Отключения", icon = "megaphone", order = 42, screen = "panel"))
