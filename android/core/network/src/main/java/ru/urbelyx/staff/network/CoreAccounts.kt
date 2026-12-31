package ru.urbelyx.staff.network

import org.json.JSONObject

/** Лицевой счёт в списке. [active] = false — счёт закрыт. */
data class AccountRow(val id: String, val number: String, val houseId: String?, val place: String, val active: Boolean)
data class AccountList(val items: List<AccountRow>, val total: Int)
/** [kind]: mobile, landline, other. */
data class AccountPhone(val number: String, val kind: String)
/** [amount] пуст — сумма скрыта по правам, а не ноль. */
data class AccountDebt(val amount: Double?, val months: Int, val powerOffSince: String?)
data class AccountReceipt(val period: String, val toPay: Double?, val charged: Double?)
data class AccountPayment(val paidOn: String, val amount: Double, val channel: String?)
data class AccountMeter(
    val id: String, val service: String, val serialNumber: String?, val nextVerificationOn: String?, val overdue: Boolean,
    val lastValue: String?, val lastReadOn: String?,
)
/** Заявка по адресу. [number] пуст у заявки без номера: открыть её из приложения нельзя. */
data class PlaceTask(val id: String, val number: Long?, val title: String, val status: String, val createdAt: String)

/** Карточка жителя (`GET /accounts/{id}`). Плательщик и телефоны — личные данные: только в памяти, на телефон не пишутся. */
data class AccountCard(
    val row: AccountRow, val serviceName: String?, val entrance: String?, val floor: String?, val payerName: String?, val payerDeceased: Boolean,
    val phones: List<AccountPhone>, val debt: AccountDebt?, val receipt: AccountReceipt?, val payments: List<AccountPayment>,
    val meters: List<AccountMeter>, val tasks: List<PlaceTask>, val botLink: String?, val dataAt: String?,
    /** Сумма долга этому человеку не положена: «долга нет» по такой карточке утверждать нельзя. */
    val debtHidden: Boolean = false,
)

/** Карточка дома (`GET /houses/{id}/card`): только числа и заявки, без личных данных. */
data class HouseCard(
    val id: String, val address: String, val serviceName: String?, val floors: Int?, val entrances: Int?, val builtYear: Int?,
    val accounts: Int, val debtorAccounts: Int, val debtorAmount: Double?, val metersOverdue: Int, val openTasks: Int, val tasks: List<PlaceTask>,
)

/** Привязка жителя из бота к счёту: телефон не совпал, решает сотрудник (право accounts.confirm). */
data class AccountLink(
    val id: String, val status: String, val reason: String?, val accountId: String, val accountNumber: String, val place: String,
    val residentName: String?, val createdAt: String, val decidedAt: String?,
)
data class AccountLinks(val items: List<AccountLink>, val total: Int)
enum class LinkStatus(val code: String) { PENDING("pending"), CONFIRMED("confirmed"), REJECTED("rejected"), REVOKED("revoked") }
enum class LinkDecision(val path: String) { CONFIRM("confirm"), REJECT("reject"), REVOKE("revoke") }

/** Сумма так же, как в «Должниках»: «1 234,50 ₽». */
fun rubles(value: Double): String = CoreDebts.money(value)

/** «Жители» и карточка дома: договор `/accounts`, `/houses/{id}/card`, `/account-links`. Охват (служба или вся организация) считает ядро. */
internal class CoreAccounts(private val http: CoreHttp) {

    fun find(token: String, query: String, offset: Int): AccountList {
        val json = http.json("GET", "/accounts" + CoreHttp.query("q" to query.trim().take(100), "limit" to PAGE, "offset" to offset), token)
        val items = json.optJSONArray("items").objects().map(::row)
        return AccountList(items, json.optInt("total", items.size))
    }

    fun card(token: String, id: String): AccountCard {
        val json = http.json("GET", "/accounts/${CoreHttp.q(id)}", token)
        return AccountCard(
            row = row(json), serviceName = json.coreText("serviceName"), entrance = json.coreText("entrance"), floor = json.coreText("floor"),
            payerName = json.coreText("payerName"), payerDeceased = json.optBoolean("payerDeceased"),
            phones = json.optJSONArray("phones").objects().map { AccountPhone(it.optString("number"), it.optString("kind")) },
            debt = json.optJSONObject("debt")?.let { AccountDebt(it.sum("amount"), it.optInt("months"), it.coreText("powerOffSince")) },
            receipt = json.optJSONObject("receipt")?.let { AccountReceipt(it.optString("period"), it.sum("toPay"), it.sum("charged")) },
            payments = json.optJSONArray("payments").objects().map { AccountPayment(it.optString("paidOn"), it.optDouble("amount", 0.0), it.coreText("channel")) },
            meters = json.optJSONArray("meters").objects().map {
                val last = it.optJSONObject("lastReading")
                AccountMeter(it.optString("id"), it.optString("service"), it.coreText("serialNumber"), it.coreText("nextVerificationOn"), it.optBoolean("overdue"),
                    last?.coreText("value"), last?.coreText("readOn"))
            },
            tasks = tasks(json), botLink = json.coreText("botLink"), dataAt = json.coreText("dataAt"),
            debtHidden = json.optJSONArray("hidden")?.let { h -> (0 until h.length()).any { h.optString(it) == "debt" } } ?: false,
        )
    }

    fun house(token: String, id: String): HouseCard {
        val json = http.json("GET", "/houses/${CoreHttp.q(id)}/card", token)
        val debtors = json.optJSONObject("debtors")
        return HouseCard(
            id = json.getString("id"), address = json.optString("address"), serviceName = json.coreText("serviceName"),
            floors = json.count("floors"), entrances = json.count("entrances"), builtYear = json.count("builtYear"), accounts = json.optInt("accounts"),
            debtorAccounts = debtors?.optInt("accounts") ?: 0, debtorAmount = debtors?.sum("amount"),
            metersOverdue = json.optInt("metersOverdue"), openTasks = json.optInt("openTasks"), tasks = tasks(json),
        )
    }

    fun houses(token: String, query: String): List<HouseChoice> =
        http.json("GET", "/houses" + CoreHttp.query("q" to query.trim().take(100), "limit" to PAGE), token).optJSONArray("items").objects()
            .map { HouseChoice(it.getString("id"), it.optString("addressText"), it.coreText("serviceId")) }

    fun links(token: String, status: LinkStatus): AccountLinks {
        val json = http.json("GET", "/account-links" + CoreHttp.query("status" to status.code, "limit" to PAGE), token)
        val items = json.optJSONArray("items").objects().map {
            AccountLink(it.getString("id"), it.optString("status"), it.coreText("reason"), it.getString("accountId"), it.optString("accountNumber"), place(it),
                it.coreText("residentName"), it.optString("createdAt"), it.coreText("decidedAt"))
        }
        return AccountLinks(items, json.optInt("total", items.size))
    }

    fun decide(token: String, linkId: String, decision: LinkDecision) { http.json("POST", "/account-links/${CoreHttp.q(linkId)}/${decision.path}", token) }

    private fun row(json: JSONObject) = AccountRow(json.getString("id"), json.optString("number"), json.coreText("houseId"), place(json), json.optBoolean("active", true))

    private fun place(json: JSONObject) = listOfNotNull(json.coreText("address") ?: "Дом не найден в реестре", json.coreText("premise")?.let(::coreFlat)).joinToString(", ")

    private fun tasks(json: JSONObject) = json.optJSONArray("tasks").objects().map {
        PlaceTask(it.optString("id"), if (it.isNull("number")) null else it.optLong("number"), it.optString("title"), it.optString("status"), it.optString("createdAt"))
    }

    private fun JSONObject.sum(name: String): Double? = if (isNull(name)) null else optDouble(name, 0.0)

    private fun JSONObject.count(name: String): Int? = if (isNull(name)) null else optInt(name)

    companion object {
        const val ID = "accounts"
        const val PAGE = 50
    }
}
