package ru.urbelyx.staff.work

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ru.urbelyx.staff.network.OutageView
import ru.urbelyx.staff.network.StaffModule
import ru.urbelyx.staff.network.WorkerApiException
import java.io.IOException

/** Что сказать, когда раздел не загрузился. Отказ ядра уже написан по-русски, остальное — про связь. */
internal fun panelError(failure: Exception): String = when {
    failure is WorkerApiException && failure.status == 403 -> "Раздел больше недоступен вашей роли. Обновите меню."
    failure is WorkerApiException && failure.status == 404 -> "Не найдено. Возможно, это другой участок или запись уже убрали."
    failure is WorkerApiException -> failure.message ?: "Сервер ответил непонятно. Попробуйте ещё раз."
    failure is IOException -> "Нет связи. Этот раздел открывается только с интернетом."
    else -> "Не получилось загрузить. Попробуйте ещё раз."
}

/** Запрос в фоне, а ответ или отказ — снова на главном потоке: состояние экрана меняем только там. */
internal suspend fun <T> askServer(call: () -> T): T {
    val answer = withContext(Dispatchers.IO) { runCatching(call) }
    return withContext(Dispatchers.Main.immediate) { answer.getOrThrow() }
}

/** Одна загрузка: пока идёт новая или связь пропала, на экране остаётся прежнее. Ответ на старый запрос новый не затирает. */
@Stable
internal class Loaded<T> {
    var value by mutableStateOf<T?>(null); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var turn = 0
    /** Что именно загружено: слова поиска, отбор, номер обновления. */
    var stamp: Any? = null; private set

    /** Уже загружено ровно то, что просят сейчас. */
    fun has(wanted: Any?): Boolean = value != null && stamp == wanted

    /**
     * [wanted] — что именно просили (слова поиска, номер обновления): по нему видно, нужна ли новая загрузка.
     * [quiet] — экран обновился сам, человек ничего не нажимал: без полосы и без ошибки, прежнее остаётся.
     */
    suspend fun load(onSignedOut: (Exception) -> Unit, wanted: Any? = stamp, quiet: Boolean = false, call: () -> T) {
        val mine = ++turn
        if (!quiet) { loading = true; error = null }
        try {
            val fresh = askServer { call() }
            if (mine == turn) { value = fresh; stamp = wanted; error = null }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (mine != turn) return
            if (failure is WorkerApiException && failure.status == 401) onSignedOut(failure) else if (!quiet) error = panelError(failure)
        } finally {
            if (mine == turn) loading = false
        }
    }

    /** Ответ на действие уже свежий: спрашивать заново незачем, а запрос в пути устарел. */
    fun put(fresh: T) { turn++; value = fresh; loading = false; error = null }

    fun clear() { turn++; stamp = null; value = null; loading = false; error = null }
}

/** Открытая поверх списка карточка. */
internal enum class PanelPage { ACCOUNT, HOUSE, OUTAGE, OUTAGE_FORM, OUTAGE_ACT, STAND_IN, STAND_IN_FORM, STAND_IN_ORDER, POWER_FORM, HANDOUT }
internal data class PanelCard(val page: PanelPage, val id: String)

/**
 * Разделы панели в приложении («Жители» и следующие). Переживает «Назад», поворот и открытую поверх карточку заявки.
 * Сохраняется место (раздел, строка поиска, номера карточек) и набранная форма отключения. Имена, телефоны и долги живут в памяти, пока карточка открыта.
 * Чужое место не видно: оно привязано к вошедшему ([owner]).
 */
@Stable
class PanelState internal constructor(owner: String = "", section: String? = null, cards: List<PanelCard> = emptyList()) {
    var owner by mutableStateOf(owner); private set
    var section by mutableStateOf(section); private set
    internal var cards by mutableStateOf(cards); private set
    internal val residents = ResidentsState()
    internal val outages = OutagesState()
    internal val journal = JournalState()
    internal val standIns = StandInsState()
    internal val away = AwayState()
    /** Растёт от «Обновить» и «Повторить». */
    internal var refresh by mutableStateOf(0); private set
    private val loads = mutableMapOf<String, Loaded<*>>()

    internal val card: PanelCard? get() = cards.lastOrNull()

    fun shownTo(person: String?): Boolean = section != null && person != null && owner == person

    fun open(person: String, id: String) {
        if (owner != person) { clear(); owner = person }
        if (section != id) { closeCards(); section = id }
    }

    internal fun reload() { refresh++; outages.forgetMessage(); standIns.forgetMessage(); away.forgetMessage() }

    internal fun show(next: PanelCard) { if (card != next) cards = cards + next }

    /** Форма или действие закончены: вместо них карточка того, что получилось. */
    internal fun replace(next: PanelCard) { cards = cards.dropLast(1) - next + next }

    /** Шаг назад: из карточки — к прежней карточке или списку. false — открыт сам список. */
    fun back(): Boolean {
        val closed = card ?: return false
        cards = cards.dropLast(1)
        outages.forgetMessage(); standIns.forgetMessage()
        if (cards.none { it.id == closed.id }) loads.keys.removeAll { it.endsWith(closed.id) }
        return true
    }

    /** Раздел закрыт. Строка поиска остаётся, личные данные уходят из памяти. */
    fun close() { closeCards(); section = null; residents.forget(); outages.forget(); journal.forget(); standIns.forget(); away.forgetMessage() }

    /** Вышли из приложения или вошёл другой человек. */
    fun clear() { close(); owner = ""; residents.clear(); outages.clear(); journal.clear(); standIns.clear(); away.clear() }

    /** Права перечитаны: раздел, которого у человека больше нет, закрывается. */
    fun keepOnly(modules: List<StaffModule>) { if (section != null && modules.none { it.id == section && it.isPanel }) close() }

    /** Загрузка для открытой карточки: живёт столько же, сколько карточка. */
    @Suppress("UNCHECKED_CAST")
    internal fun <T> slot(kind: String, id: String): Loaded<T> = loads.getOrPut("$kind:$id") { Loaded<T>() } as Loaded<T>

    /** От чего зависит, что где стоит на экране: см. settledTaps. */
    internal fun look(): Any = listOf(residents.look(), outages.look(), journal.look(), standIns.look(), away.look(), loads.values.map { it.value?.hashCode() to it.error })

    private fun closeCards() { cards = emptyList(); loads.clear() }

    companion object {
        val Saver: Saver<PanelState, String> = Saver(
            save = { state ->
                JSONObject().put("owner", state.owner).put("section", state.section ?: "").put("tab", state.residents.tab.name).put("query", state.residents.query)
                    .put("view", state.outages.view?.name ?: "").put("drafts", JSONArray(state.outages.drafts.values.map { it.toJson() })).put("act", state.outages.act?.toJson() ?: JSONObject.NULL)
                    .put("journal", state.journal.toJson()).put("standIns", state.standIns.toJson()).put("away", state.away.toJson())
                    .put("cards", JSONArray(state.cards.map { "${it.page.name}:${it.id}" })).toString()
            },
            restore = { text ->
                runCatching {
                    val json = JSONObject(text)
                    val saved = json.getJSONArray("cards")
                    val cards = (0 until saved.length()).map { saved.getString(it) }.map { PanelCard(PanelPage.valueOf(it.substringBefore(':')), it.substringAfter(':')) }
                    PanelState(json.getString("owner"), json.getString("section").ifEmpty { null }, cards).apply {
                        residents.tab = ResidentsTab.valueOf(json.getString("tab")); residents.query = json.getString("query")
                        outages.view = json.getString("view").ifEmpty { null }?.let { OutageView.valueOf(it) }
                        journal.restore(json.getJSONObject("journal")); standIns.restore(json.getJSONObject("standIns")); away.restore(json.getJSONObject("away"))
                        val drafts = json.getJSONArray("drafts")
                        (0 until drafts.length()).forEach { outages.startDraft(OutageDraft.from(drafts.getJSONObject(it))) }
                        json.optJSONObject("act")?.let { outages.startAct(OutageAct.from(it)) }
                    }
                }.getOrElse { PanelState() }
            },
        )
    }
}
