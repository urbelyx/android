package ru.urbelyx.staff.work

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import org.json.JSONObject
import ru.urbelyx.staff.network.JournalFilter
import ru.urbelyx.staff.network.JournalPage
import ru.urbelyx.staff.network.StaffMobileApi

internal interface JournalSource {
    fun page(filter: JournalFilter, cursor: String?): JournalPage
    fun people(): List<Pair<String, String>>
    fun services(): List<Pair<String, String>>
}

internal class CoreJournalSource(private val api: StaffMobileApi, private val token: String) : JournalSource {
    override fun page(filter: JournalFilter, cursor: String?) = api.journal(token, filter, cursor)
    override fun people() = api.staffNames(token)
    override fun services() = api.outageServices(token).map { it.id to it.title }
}

/** Отбор журнала и прочитанные страницы. Даты — «2030-01-02», пусто — без отбора. */
@Stable
internal class JournalState {
    var section by mutableStateOf("")
    var actor by mutableStateOf("")
    var number by mutableStateOf("")
    var from by mutableStateOf("")
    var to by mutableStateOf("")
    val list = Loaded<JournalPage>()
    val people = Loaded<List<Pair<String, String>>>()
    val services = Loaded<List<Pair<String, String>>>()
    val scroll = LazyListState()

    val filter: JournalFilter get() = JournalFilter(actor.ifEmpty { null }, section.ifEmpty { null }, number.toLongOrNull()?.takeIf { it > 0 },
        from.takeIf { it.isNotEmpty() }?.let { JournalTexts.start(it, after = false) }, to.takeIf { it.isNotEmpty() }?.let { JournalTexts.start(it, after = true) })
    val filtered: Boolean get() = filter != JournalFilter()

    /** Показанное загружено по нынешнему отбору: иначе «ещё» приклеит записи другого отбора. */
    val hasMore: Boolean get() = list.value?.nextCursor != null && (list.stamp as? Pair<*, *>)?.first == filter

    suspend fun load(source: JournalSource, refresh: Int, signedOut: (Exception) -> Unit) {
        val asked = filter
        val wanted = asked to refresh
        if (list.has(wanted)) return
        // Номер набирают по цифре: ждём, пока человек остановится.
        if (list.value != null) { delay(300); scroll.requestScrollToItem(0) }
        list.load(signedOut, wanted) { source.page(asked, null) }
    }

    suspend fun more(source: JournalSource, signedOut: (Exception) -> Unit) {
        val shown = list.value ?: return
        val asked = filter
        if (list.loading || !hasMore) return
        list.load(signedOut) { source.page(asked, shown.nextCursor).let { JournalPage((shown.items + it.items).distinctBy { row -> row.id }, it.nextCursor) } }
    }

    /** Имена нужны только для подписей и отбора: не пришли — журнал всё равно читается. */
    suspend fun names(source: JournalSource, signedOut: (Exception) -> Unit) {
        if (people.value == null) people.load(signedOut, quiet = true) { source.people() }
        if (services.value == null) services.load(signedOut, quiet = true) { source.services() }
    }

    fun reset() { section = ""; actor = ""; number = ""; from = ""; to = "" }
    fun forget() { list.clear(); people.clear(); services.clear() }
    fun clear() { forget(); reset() }
    fun look(): Any = listOf(list.value?.items?.map { it.id }, list.error, people.value?.size, filtered)

    fun toJson(): JSONObject = JSONObject().put("section", section).put("actor", actor).put("number", number).put("from", from).put("to", to)
    fun restore(json: JSONObject) { section = json.getString("section"); actor = json.getString("actor"); number = json.getString("number"); from = json.getString("from"); to = json.getString("to") }
}
