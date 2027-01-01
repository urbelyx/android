package ru.urbelyx.staff.work

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import ru.urbelyx.staff.network.WorkerApiException
import ru.urbelyx.staff.network.AccountCard
import ru.urbelyx.staff.network.AccountLinks
import ru.urbelyx.staff.network.AccountList
import ru.urbelyx.staff.network.HouseCard
import ru.urbelyx.staff.network.HouseChatInfo
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.HouseRecordLine
import ru.urbelyx.staff.network.LinkDecision
import ru.urbelyx.staff.network.LinkStatus
import ru.urbelyx.staff.network.StaffMobileApi

/** Не 404 и не 403: у них в разделах свои общие слова. */
private const val HOUSE_CLOSED = 410
private const val HOUSE_NOT_YOURS = "Карточка этого дома вам не открыта: он закреплён за другим участком или участок ему ещё не указан."

/** Откуда «Жители» берут данные; в проверках подменяется. */
internal interface ResidentsSource {
    fun accounts(query: String, offset: Int): AccountList
    fun account(id: String): AccountCard
    fun houses(query: String): List<HouseChoice>
    fun house(id: String): HouseCard
    fun records(houseId: String): List<HouseRecordLine>
    fun chats(houseId: String): List<HouseChatInfo>
    fun links(status: LinkStatus): AccountLinks
    fun decide(linkId: String, decision: LinkDecision)
}

internal class CoreResidents(private val api: StaffMobileApi, private val token: String) : ResidentsSource {
    override fun accounts(query: String, offset: Int) = api.findAccounts(token, query, offset)
    override fun account(id: String) = api.account(token, id)
    override fun houses(query: String) = api.findHouseCards(token, query)
    override fun house(id: String) = try { api.houseCard(token, id) } catch (failure: WorkerApiException) {
        // Поиск ядро ведёт по всем домам, а карточку отдаёт только своему участку: «не найдено» сбило бы с толку.
        throw if (failure.status == 404) WorkerApiException(HOUSE_CLOSED, HOUSE_NOT_YOURS) else failure
    }
    override fun records(houseId: String) = api.houseRecords(token, houseId)
    override fun chats(houseId: String) = api.houseChats(token, houseId)
    override fun links(status: LinkStatus) = api.accountLinks(token, status)
    override fun decide(linkId: String, decision: LinkDecision) = api.decideAccountLink(token, linkId, decision)
}

internal enum class ResidentsTab(val title: String) { PEOPLE("Жители"), HOUSES("Дома"), LINKS("Привязки из бота") }

/** С какого числа букв ищем: столько же требует ядро. */
internal const val RESIDENTS_QUERY_MIN = 2

/** Найденное вместе со словами, по которым искали. */
internal data class Found<T>(val query: String, val result: T)

/** Поиск жителей и домов, привязки из бота. Строка поиска общая: набрал улицу и переключил «Жители» на «Дома». */
@Stable
internal class ResidentsState {
    var tab by mutableStateOf(ResidentsTab.PEOPLE)
    var query by mutableStateOf("")
    var linkStatus by mutableStateOf(LinkStatus.PENDING)
    val accounts = Loaded<Found<AccountList>>()
    val houses = Loaded<Found<List<HouseChoice>>>()
    val links = Loaded<Found<AccountLinks>>()
    /** Привязка, решение по которой сейчас уходит. */
    var deciding by mutableStateOf<String?>(null); private set
    var decideError by mutableStateOf<String?>(null); private set
    val scroll = LazyListState()

    val words: String get() = query.trim()

    /** Найти по словам, когда человек перестал печатать. Уже найденное заново не спрашиваем. */
    suspend fun search(source: ResidentsSource, refresh: Int, signedOut: (Exception) -> Unit) {
        val asked = words
        val wanted = asked to refresh
        if (asked.length < RESIDENTS_QUERY_MIN || (if (tab == ResidentsTab.HOUSES) houses else accounts).has(wanted)) return
        delay(300)
        scroll.requestScrollToItem(0)
        if (tab == ResidentsTab.HOUSES) houses.load(signedOut, wanted) { Found(asked, source.houses(asked)) }
        else accounts.load(signedOut, wanted) { Found(asked, source.accounts(asked, 0)) }
    }

    /** Следующая страница того же поиска. Повтор строки между страницами показываем один раз. */
    suspend fun more(source: ResidentsSource, signedOut: (Exception) -> Unit) {
        val shown = accounts.value ?: return
        if (accounts.loading) return
        accounts.load(signedOut) {
            val next = source.accounts(shown.query, shown.result.items.size)
            Found(shown.query, AccountList((shown.result.items + next.items).distinctBy { it.id }, next.total))
        }
    }

    suspend fun loadLinks(source: ResidentsSource, refresh: Int, signedOut: (Exception) -> Unit) {
        val asked = linkStatus
        links.load(signedOut, asked to refresh) { Found(asked.code, source.links(asked)) }
    }

    /** Решение по привязке. Кто-то мог решить раньше: список после ответа перечитываем в любом случае. */
    suspend fun decide(source: ResidentsSource, linkId: String, decision: LinkDecision, refresh: Int, signedOut: (Exception) -> Unit) {
        if (deciding != null) return
        deciding = linkId; decideError = null
        val sent = Loaded<Boolean>()
        try {
            sent.load(signedOut) { source.decide(linkId, decision); true }
            decideError = sent.error
            loadLinks(source, refresh, signedOut)
        } finally { deciding = null }
    }

    fun forgetDecision() { decideError = null }

    fun forget() { accounts.clear(); houses.clear(); links.clear(); decideError = null }

    fun clear() { forget(); query = ""; tab = ResidentsTab.PEOPLE; linkStatus = LinkStatus.PENDING }

    fun look(): Any = listOf(tab, accounts.value?.result?.items?.map { it.id }, houses.value?.result?.map { it.id }, links.value?.result?.items?.map { it.id to it.status },
        accounts.error, houses.error, links.error, decideError)
}
