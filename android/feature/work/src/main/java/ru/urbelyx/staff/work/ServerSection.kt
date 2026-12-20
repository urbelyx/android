@file:OptIn(ExperimentalLayoutApi::class)

package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.QuickFilters
import ru.urbelyx.staff.design.ui.StatusPill
import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.design.ui.staffFieldColors
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.SectionBadge
import ru.urbelyx.staff.network.SectionDetail
import ru.urbelyx.staff.network.SectionItem
import ru.urbelyx.staff.network.SectionPage
import ru.urbelyx.staff.network.StaffMobileApi
import ru.urbelyx.staff.network.StaffModule
import ru.urbelyx.staff.network.WorkerApiException

/**
 * Универсальный раздел, описанный сервером (`screen: "view"` в `GET /me`).
 * Право роли дали — раздел появился в меню; убрали — пропал. Новая версия приложения для этого не нужна.
 * Данные раздела живут только в памяти и пропадают при выходе: на телефон ничего не сохраняется.
 */
class ServerSectionState {
    var sectionId by mutableStateOf<String?>(null); private set
    var page by mutableStateOf<SectionPage?>(null); private set
    var items by mutableStateOf<List<SectionItem>>(emptyList()); private set
    var card by mutableStateOf<SectionDetail?>(null); private set
    var query by mutableStateOf("")
    var filter by mutableStateOf("")
    var loading by mutableStateOf(false); private set
    var loadingMore by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)

    val isOpen: Boolean get() = sectionId != null

    fun open(id: String) {
        if (sectionId != id) { page = null; items = emptyList(); query = ""; filter = "" }
        sectionId = id; card = null; error = null
    }

    fun close() { sectionId = null; page = null; items = emptyList(); card = null; query = ""; filter = ""; error = null }

    fun closeCard() { card = null; error = null }

    /** Права перечитаны: раздел, который роль больше не видит, закрывается. */
    fun keepOnly(modules: List<StaffModule>) { if (sectionId != null && modules.none { it.id == sectionId && it.isServerView }) close() }

    /** Первая страница с текущими поиском и отбором. */
    suspend fun reload(api: StaffMobileApi, token: String, failure: (Exception) -> String) {
        val id = sectionId ?: return
        loading = true; error = null
        try {
            val fresh = withContext(Dispatchers.IO) { api.sectionView(token, id, query, filter) }
            if (sectionId != id) return
            page = fresh; items = fresh.items; filter = fresh.filter
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
        } catch (problem: Exception) { handle(problem, failure) } finally { loading = false }
    }

    suspend fun loadMore(api: StaffMobileApi, token: String, failure: (Exception) -> String) {
        val id = sectionId ?: return
        val next = page?.nextOffset ?: return
        if (loadingMore) return
        loadingMore = true; error = null
        try {
            val more = withContext(Dispatchers.IO) { api.sectionView(token, id, query, filter, next) }
            if (sectionId != id) return
            page = more; items = (items + more.items).distinctBy { it.id }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
        } catch (problem: Exception) { handle(problem, failure) } finally { loadingMore = false }
    }

    suspend fun openItem(api: StaffMobileApi, token: String, itemId: String, failure: (Exception) -> String) {
        val id = sectionId ?: return
        loading = true; error = null
        try {
            val detail = withContext(Dispatchers.IO) { api.sectionItem(token, id, itemId) }
            if (sectionId == id) card = detail
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
        } catch (problem: Exception) { handle(problem, failure) } finally { loading = false }
    }

    private fun handle(problem: Exception, failure: (Exception) -> String) {
        // 401 (вход отозван) разбирает оболочка: она переводит на экран входа. Здесь — понятный текст на экране раздела.
        if (problem is WorkerApiException && problem.status == 401) throw problem
        error = if (problem is WorkerApiException && problem.status == 403) "Раздел больше недоступен вашей роли. Обновите меню." else failure(problem)
    }
}

private fun SectionBadge.tone(): Tone = when (tone) {
    "danger" -> Tone.OVERDUE
    "warning" -> Tone.RETURNED
    "success" -> Tone.DONE
    "info" -> Tone.REVIEW
    else -> Tone.NEW
}

private val CardShape = RoundedCornerShape(16.dp)

/** Список раздела: поиск, отборы, строки, «Показать ещё». Шапку рисует оболочка. */
@Composable
fun ServerSectionListScreen(
    state: ServerSectionState,
    offline: Boolean,
    onSearch: () -> Unit,
    onFilter: (String) -> Unit,
    onOpen: (SectionItem) -> Unit,
    onMore: () -> Unit,
) {
    val p = staffPalette
    val page = state.page
    LazyColumn(Modifier.fillMaxSize().testTag("section_list"), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp)) {
        page?.searchPlaceholder?.let { placeholder ->
            item {
                OutlinedTextField(
                    value = state.query, onValueChange = { state.query = it.take(100) },
                    modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().testTag("section_search"),
                    placeholder = { Text(placeholder) }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = staffFieldColors(),
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = if (state.query.isNotEmpty()) {
                        { IconButton(onClick = { state.query = ""; onSearch() }, modifier = Modifier.testTag("section_search_clear")) { Icon(Icons.Filled.Close, "Очистить поиск") } }
                    } else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                )
            }
        }
        if (page != null && page.filters.size > 1) item {
            QuickFilters(page.filters.map { it.label to null }, page.filters.indexOfFirst { it.id == state.filter }.coerceAtLeast(0),
                onSelect = { onFilter(page.filters[it].id) }, tags = page.filters.map { "section_filter_${it.id}" })
        }
        if (offline) item { Column(Modifier.padding(horizontal = 16.dp)) { ErrorMessage("Нет связи. Список обновится, когда появится интернет.") } }
        state.error?.let { message -> item { Column(Modifier.padding(horizontal = 16.dp).testTag("section_error")) { ErrorMessage(message) } } }
        page?.summary?.let { summary -> item { Text(summary, Modifier.padding(horizontal = 20.dp), color = p.muted, fontSize = 13.sp) } }
        if (state.loading && state.items.isEmpty()) item { EmptyState("Загружаем…", modifier = Modifier.padding(horizontal = 16.dp)) }
        if (!state.loading && page != null && state.items.isEmpty() && state.error == null) item {
            EmptyState(page.emptyText, modifier = Modifier.padding(horizontal = 16.dp).testTag("section_empty"))
        }
        items(state.items, key = { it.id }) { row ->
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(CardShape).background(p.surface).border(1.dp, p.line, CardShape)
                    .clickable(enabled = !state.loading) { onOpen(row) }.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp).testTag("section_row_${row.id}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.title, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 21.sp)
                    row.subtitle?.let { Text(it, color = p.ink.copy(alpha = .8f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp) }
                    row.lines.forEach { Text(it, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    row.badge?.let { FlowRow(Modifier.padding(top = 2.dp)) { StatusPill(it.text, it.tone()) } }
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(24.dp), tint = p.muted)
            }
        }
        if (page?.nextOffset != null && state.items.isNotEmpty()) item {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                TextButton(onClick = onMore, enabled = !state.loadingMore, modifier = Modifier.heightIn(min = 48.dp).testTag("section_more")) {
                    Text(if (state.loadingMore) "Загружаем…" else "Показать ещё", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Карточка записи раздела: заголовок, метка и поля «подпись — значение». */
@Composable
fun ServerSectionCardScreen(card: SectionDetail, error: String?) {
    val p = staffPalette
    LazyColumn(Modifier.fillMaxSize().testTag("section_card"), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(16.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(card.title, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 24.sp)
                card.subtitle?.let { Text(it, color = p.muted, fontSize = 14.sp, lineHeight = 19.sp) }
                card.badge?.let { StatusPill(it.text, it.tone()) }
            }
        }
        error?.let { item { ErrorMessage(it) } }
        if (card.fields.isNotEmpty()) item {
            Column(Modifier.fillMaxWidth().clip(CardShape).background(p.surface).border(1.dp, p.line, CardShape)) {
                card.fields.forEachIndexed { index, field ->
                    if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(field.label, color = p.muted, fontSize = 13.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(field.value, color = p.ink, fontSize = 16.sp, lineHeight = 21.sp)
                    }
                }
            }
        }
    }
}
