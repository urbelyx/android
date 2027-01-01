package ru.urbelyx.staff.work

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import org.json.JSONObject
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.NewTaskOptions
import ru.urbelyx.staff.network.NewTaskTarget
import ru.urbelyx.staff.network.SavedNewTask
import ru.urbelyx.staff.network.WorkTypeChoice
import ru.urbelyx.staff.network.WorkerApiException
import ru.urbelyx.staff.network.newTaskBody
import ru.urbelyx.staff.network.newTaskTarget
import java.io.IOException
import java.util.UUID

const val CREATE_CAPABILITY = "application.create"
internal const val NEW_TASK_UNKNOWN = "Сервер не ответил. Заявка могла уже появиться. Нажмите «Повторить»: вторая не появится."
/** Заявка ждёт связи на телефоне. Об опасности говорим сразу: до отправки по ней никто не приедет. */
internal const val NEW_TASK_KEPT = "Заявка сохранена на телефоне и уйдёт сама, когда появится связь. Опасно? Звоните 112."
private const val NO_SERVICE = "Вы не прикреплены ни к одной службе. Сообщите диспетчеру: заявку заведёт он."

/** Набранное в новой заявке. [key] — один на черновик: сколько бы раз ни нажали «Создать», ядро заведёт одну заявку. */
data class NewTaskDraft(
    val address: String = "", val house: HouseChoice? = null, val premise: String = "", val phone: String = "", val text: String = "",
    val workType: WorkTypeChoice? = null, val serviceId: String = "", val key: String = UUID.randomUUID().toString(),
    /** Отправлено, а точного ответа нет: заявка могла уже появиться. Повторяем ровно это: другое с тем же ключом ядро не примет. */
    val sent: String? = null,
    /** Когда набрали впервые, по часам телефона. Есть только у заявки, вернувшейся из очереди: срок у жителя идёт с первого раза. */
    val typedAt: Long? = null,
) {
    val isBlank: Boolean get() = house == null && workType == null && sent == null && listOf(address, premise, phone, text, serviceId).all { it.isBlank() }
}

/** Куда уйдёт заявка и чего ещё не хватает. [stop] — завести её этот человек не может. */
internal data class NewTaskCheck(val target: NewTaskTarget, val missing: List<String>) {
    val stop: String? get() = target.stop
    val ready: Boolean get() = stop == null && missing.isEmpty()
}

internal fun checkNewTask(draft: NewTaskDraft, options: NewTaskOptions?): NewTaskCheck {
    val target = options?.let { newTaskTarget(it, draft.house, draft.workType) } ?: NewTaskTarget()
    if (target.choose && options?.own.isNullOrEmpty()) return NewTaskCheck(NewTaskTarget(stop = NO_SERVICE), emptyList())
    return NewTaskCheck(target, buildList {
        if (draft.address.isBlank()) add("адрес")
        if (draft.text.isBlank()) add("что случилось")
        // Городской номер без кода — пять цифр: короче бывает только недописанный.
        if (draft.phone.isNotBlank() && draft.phone.count(Char::isDigit) < 5) add("телефон целиком")
        if (options == null || draft.workType == null) add("вид работ")
        if (target.choose && options?.own.orEmpty().none { it.id == draft.serviceId }) add("служба")
    })
}

/**
 * Новая заявка: форма и её черновик. Живёт дольше экрана: «Назад», поворот, открытая по уведомлению карточка и обрыв связи
 * набранное не стирают. Без связи готовая заявка уходит в зашифрованную очередь телефона и отправляется сама.
 * Чужой черновик не виден: он привязан к вошедшему ([owner]) и стирается при выходе.
 */
@Stable
class NewTaskState internal constructor(owner: String = "", open: Boolean = false, draft: NewTaskDraft = NewTaskDraft()) {
    var owner by mutableStateOf(owner); private set
    var open by mutableStateOf(open); private set
    var draft by mutableStateOf(draft); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf(draft.sent?.let { NEW_TASK_UNKNOWN }); private set
    var options by mutableStateOf<NewTaskOptions?>(null); private set
    var optionsFailed by mutableStateOf(false); private set

    fun openFor(person: String) {
        if (owner != person) { clear(); owner = person }
        open = true
    }

    fun shownTo(person: String?): Boolean = open && person != null && owner == person

    /** Форма свободна: набранное в ней сейчас не затрём. */
    fun canTakeBack(person: String): Boolean = !busy && (owner != person || draft.isBlank)

    /** Отклонённую заявку вернуть в форму: ядро её не завело, поэтому ключ новый. [reason] — почему не приняло. */
    fun takeBack(person: String, saved: String, reason: String?, typedAt: Long? = null) {
        openFor(person)
        draft = runCatching { draftFrom(JSONObject(saved)) }.getOrDefault(NewTaskDraft()).copy(key = UUID.randomUUID().toString(), sent = null, typedAt = typedAt)
        error = reason
    }

    /** Экран закрыт, набранное остаётся. */
    fun close() { open = false }

    fun reset() { draft = NewTaskDraft(); error = null }

    /** Вышли из приложения или вошёл другой человек. */
    fun clear() { reset(); open = false; owner = ""; options = null; optionsFailed = false; busy = false }

    /** Пока ответ неизвестен, менять отправленное нельзя. */
    fun edit(change: NewTaskDraft.() -> NewTaskDraft) {
        if (busy || draft.sent != null) return
        draft = draft.change(); error = null
    }

    suspend fun loadOptions(load: suspend () -> NewTaskOptions) {
        val person = owner
        optionsFailed = false
        val loaded = try { load() } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            null
        }
        if (owner != person) return
        if (loaded != null) options = loaded else optionsFailed = options == null
    }

    /**
     * Отправить. Ответ — номер новой заявки; null — не вышло, причина в [error], черновик цел.
     * Второе нажатие, пока идёт первое, ничего не отправляет.
     */
    suspend fun send(
        call: suspend (body: String, key: String) -> Long, onSignedOut: (WorkerApiException) -> Unit, offline: Boolean = false,
        /** Время набора по часам ядра. Уходит и со связью: ответ может потеряться, а повтор обязан быть тем же и с верным временем. */
        saidAt: (typedAt: Long?) -> java.time.Instant? = { null },
        /** Сохранить в очередь телефона: связи нет или ядро не ответило. Черновик после этого чист. */
        keep: (suspend (saved: SavedNewTask, key: String, address: String) -> Unit)? = null,
    ): Long? {
        if (busy) return null
        val before = draft
        val check = checkNewTask(before, options)
        val type = before.workType
        val built = before.sent ?: if (check.ready && type != null) newTaskBody(type, before.house, before.address, before.premise, before.phone, before.text,
            check.target.serviceId ?: before.serviceId.takeIf { check.target.choose }) else return null
        val body = if (before.sent != null || offline) built else saidAt(before.typedAt)?.let { SavedNewTask(built, "", false).received(it).request } ?: built
        // Запоминаем до отправки: если экран пересоздадут посреди запроса, повтор уйдёт с тем же ключом и содержимым.
        draft = before.copy(sent = body); busy = true; error = null
        // Пока ждали ответа, могли выйти: чужому человеку этот черновик не возвращаем.
        fun mine() = draft.key == before.key
        suspend fun put(sent: Boolean): Boolean {
            if (keep == null || !mine()) return false
            keep(SavedNewTask(body, before.toJson().toString(), sent, before.typedAt), before.key, before.house?.address ?: before.address.trim())
            reset()
            return true
        }
        try {
            if (offline && put(sent = before.sent != null)) return null
            val number = call(body, before.key)
            if (mine()) reset()
            return number
        } catch (failure: WorkerApiException) {
            if (!mine()) return null
            val unknown = unsure(failure, before.sent != null)
            if (unknown && !aboutAccess(failure) && put(sent = true)) return null
            if (!unknown) draft = before.copy(sent = null)
            error = if (unknown && !aboutAccess(failure)) NEW_TASK_UNKNOWN else failure.message
            if (failure.status == 401) onSignedOut(failure)
        } catch (_: IOException) {
            if (mine() && !put(sent = true)) error = NEW_TASK_UNKNOWN
        } finally {
            if (mine() || draft.isBlank) busy = false
        }
        return null
    }

    companion object {
        /** Отказ ещё до самой заявки: вход, второй шаг входа, частота, версия приложения. */
        private fun aboutAccess(failure: WorkerApiException) = failure.status in setOf(401, 426, 429) || failure.code.startsWith("second_factor")

        /**
         * Дошла ли заявка. Отказы ядра точны, кроме отказов до самой заявки (вход, частота, версия): о прошлой
         * отправке без ответа они ничего не говорят. Сбой сервера или непонятный ответ — тоже «неизвестно».
         */
        private fun unsure(failure: WorkerApiException, before: Boolean): Boolean =
            failure.status >= 500 || failure.status in 200..299 || (before && aboutAccess(failure))

        val Saver: Saver<NewTaskState, String> = Saver(
            save = { state -> JSONObject().put("owner", state.owner).put("open", state.open).put("draft", state.draft.toJson()).toString() },
            restore = { text -> runCatching { JSONObject(text).let { NewTaskState(it.optString("owner"), it.optBoolean("open"), draftFrom(it.getJSONObject("draft"))) } }.getOrElse { NewTaskState() } },
        )

        private fun NewTaskDraft.toJson() = JSONObject().put("address", address).put("premise", premise).put("phone", phone).put("text", text)
            .put("serviceId", serviceId).put("key", key).put("sent", sent ?: JSONObject.NULL).put("typedAt", typedAt ?: JSONObject.NULL)
            .put("house", house?.let { JSONObject().put("id", it.id).put("address", it.address).put("serviceId", it.serviceId ?: JSONObject.NULL) } ?: JSONObject.NULL)
            .put("workType", workType?.let { JSONObject().put("id", it.id).put("title", it.title).put("serviceId", it.serviceId ?: JSONObject.NULL).put("overHouse", it.overHouse) } ?: JSONObject.NULL)

        private fun draftFrom(json: JSONObject): NewTaskDraft {
            fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)
            return NewTaskDraft(
                address = json.getString("address"), premise = json.getString("premise"), phone = json.getString("phone"), text = json.getString("text"),
                serviceId = json.getString("serviceId"), key = json.getString("key"), sent = json.text("sent"),
                typedAt = if (json.isNull("typedAt")) null else json.getLong("typedAt"),
                house = json.optJSONObject("house")?.let { HouseChoice(it.getString("id"), it.getString("address"), it.text("serviceId")) },
                workType = json.optJSONObject("workType")?.let { WorkTypeChoice(it.getString("id"), it.getString("title"), it.text("serviceId"), it.getBoolean("overHouse")) },
            )
        }
    }
}
