package ru.urbelyx.staff.work

import ru.urbelyx.staff.network.AccountCard
import ru.urbelyx.staff.network.AccountDebt
import ru.urbelyx.staff.network.AccountLink
import ru.urbelyx.staff.network.AccountLinks
import ru.urbelyx.staff.network.AccountList
import ru.urbelyx.staff.network.AccountMeter
import ru.urbelyx.staff.network.AccountPayment
import ru.urbelyx.staff.network.AccountPhone
import ru.urbelyx.staff.network.AccountReceipt
import ru.urbelyx.staff.network.AccountRow
import ru.urbelyx.staff.network.HouseCard
import ru.urbelyx.staff.network.HouseChatInfo
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.HouseRecordLine
import ru.urbelyx.staff.network.HouseTopic
import ru.urbelyx.staff.network.LinkDecision
import ru.urbelyx.staff.network.LinkStatus
import ru.urbelyx.staff.network.PlaceTask
import ru.urbelyx.staff.network.StaffModule

/** Выдуманные жители и дома. Запросы записываются. */
internal class FakeResidents : ResidentsSource {
    val asked = mutableListOf<String>()
    var fail: Exception? = null
    private val tasks = listOf(PlaceTask("t1", 41, "Течь трубы", "in_progress", "2030-01-02T10:00:00Z"), PlaceTask("t2", 32, "Нет света в подъезде", "closed", "2029-11-20T10:00:00Z"))
    private val rows = listOf(AccountRow("a1", "100200", "h1", "ул. Учебная, 15, кв. 12", true), AccountRow("a2", "100201", "h1", "ул. Учебная, 15, кв. 13", true), AccountRow("a3", "100150", "h1", "ул. Учебная, 15, кв. 13", false))

    private fun <T> answer(what: String, value: T): T { asked += what; fail?.let { throw it }; return value }

    override fun accounts(query: String, offset: Int) = answer("accounts $query $offset", if (query == "пусто") AccountList(emptyList(), 0) else AccountList(rows.drop(offset).take(2), 3))
    override fun account(id: String) = answer("account $id", AccountCard(
        rows[0], "ЖЭУ-1", "2", "4", "Образцов Пример Примерович", false, listOf(AccountPhone("+7 999 000-00-00", "mobile"), AccountPhone("3-00-00", "landline")),
        AccountDebt(12_345.6, 4, "2029-12-10"), AccountReceipt("2029-12", 13_500.0, 1_154.4),
        listOf(AccountPayment("2029-08-14", 2_000.0, "Касса"), AccountPayment("2029-07-11", 1_900.0, null)),
        listOf(AccountMeter("m1", "Холодная вода", "000111", "2029-06-01", true, "125", "2029-12-20"), AccountMeter("m2", "Электричество", "000222", "2035-06-01", false, null, null)),
        tasks, "pending", null,
    ))
    override fun houses(query: String) = answer("houses $query", listOf(HouseChoice("h1", "ул. Учебная, 15", "s1"), HouseChoice("h2", "ул. Учебная, 15А", "s1")))
    override fun house(id: String) = answer("house $id", HouseCard("h1", "ул. Учебная, 15", "ЖЭУ-1", 5, 4, 1978, 80, 6, 54_321.0, 12, 2, tasks))
    override fun records(houseId: String) = answer("records $houseId", listOf(HouseRecordLine("Учебная 15", "наш раздел", true), HouseRecordLine("Учебная 15", "Соседняя организация, управляет домами", false)))
    override fun chats(houseId: String) = answer("chats $houseId", listOf(HouseChatInfo("c", "Учебная 15", listOf(HouseTopic("x", "Пахнет газом во втором подъезде", true, 3, "заявка №41", "2030-01-02T10:00:00Z")))))
    override fun links(status: LinkStatus) = answer("links ${status.code}", AccountLinks(
        if (status == LinkStatus.PENDING) listOf(AccountLink("l1", "pending", "phone_mismatch", "a1", "100200", "ул. Учебная, 15, кв. 12", "Пример", "2030-01-02T10:00:00Z", null)) else emptyList(), 1))
    override fun decide(linkId: String, decision: LinkDecision) = answer("${decision.path} $linkId", Unit)
}

internal val residentsModules = listOf(StaffModule("accounts", 1, setOf("accounts.read", "accounts.confirm"), title = "Жители", icon = "people", order = 40, screen = "panel"))
