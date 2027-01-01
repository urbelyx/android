package ru.urbelyx.staff.work

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import java.io.IOException
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.network.AwayHeld
import ru.urbelyx.staff.network.AwayPerson
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.Handout
import ru.urbelyx.staff.network.StaffMobileApi
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.Taker
import ru.urbelyx.staff.network.WorkerApiException

/** Откуда раздел берёт данные; в проверках подменяется. */
internal interface AwaySource {
    fun held(): List<AwayHeld>
    fun handout(personId: String): Handout
    fun give(task: ForemanApplication, to: Long, key: String)
}

internal class CoreAwaySource(private val api: StaffMobileApi, private val token: String) : AwaySource {
    override fun held() = api.awayHeld(token)
    override fun handout(personId: String) = api.handout(token, personId)
    override fun give(task: ForemanApplication, to: Long, key: String) { api.assign(token, task.id, to, key, task.version) }
}

/** Слова раздела — как в панели (features/away). */
internal object AwayTexts {
    private val WHY = mapOf("vacation" to "в отпуске", "sick" to "на больничном", "business_trip" to "в командировке", "day_off" to "отгул", "offline" to "не на связи", "disabled" to "отключён")

    /** «На больничном по 28.12.2026». Конец отсутствия — начало следующего дня, поэтому вычитаем миг. */
    fun why(person: AwayPerson): String = (WHY[person.reason] ?: "отсутствует").replaceFirstChar { it.uppercase() } +
        person.until?.let { end -> " по ${panelDay(runCatching { OffsetDateTime.parse(end).toInstant().minusMillis(1).toString() }.getOrDefault(end))}" }.orEmpty()

    fun tasks(n: Int): String = "$n ${countWord(n, "заявка", "заявки", "заявок")}"

    fun summary(tasks: List<ForemanApplication>): String = listOfNotNull(
        tasks(tasks.size), count("аварийных", tasks) { StaffPriority.isEmergency(it.priority) }, count("просрочено", tasks) { StaffLanguage.isOverdue(it.dueAt) }, count("уже начато", tasks, ::started),
    ).joinToString(", ")

    private fun count(label: String, tasks: List<ForemanApplication>, fits: (ForemanApplication) -> Boolean): String? = tasks.count(fits).takeIf { it > 0 }?.let { "$label: $it" }

    fun started(task: ForemanApplication): Boolean = task.status == "in_progress"

    fun taker(t: Taker): String = listOfNotNull(t.name, t.skills.joinToString(", ").ifEmpty { "специальность не указана" }, "на смене".takeIf { t.onDuty }, tasks(t.open) + if (t.waiting > 0) ", ждут ${t.waiting}" else "").joinToString(" · ")

    /** «Течь: стояк» — вид работ и уточнение, если оно есть. */
    fun what(task: ForemanApplication): String = task.description.lineSequence().first().trim().let { title ->
        when { title.isEmpty() || title.equals(task.topic, ignoreCase = true) -> task.topic; title.startsWith("${task.topic}: ") -> title; else -> "${task.topic}: $title" }
    }
}

/** Раздача заявок отсутствующих. Выбор переживает поворот и отказ, личных данных в нём нет: только номера. */
@Stable
internal class AwayState {
    val held = Loaded<List<AwayHeld>>()
    val scroll = LazyListState()
    /** Чьи заявки раздаём и кому какую: номер заявки → сотрудник. */
    var person by mutableStateOf(""); private set
    var picks by mutableStateOf<Map<Long, Long>>(emptyMap()); private set
    /** Растёт после раздачи: заявки и список перечитываются. */
    var changes by mutableStateOf(0); private set
    /** Которая по счёту заявка передаётся; null — раздача не идёт. */
    var step by mutableStateOf<Int?>(null); private set
    var failed by mutableStateOf<List<String>>(emptyList()); private set
    var notice by mutableStateOf<String?>(null); private set
    /** Ключ операции — «эта версия этой заявки этому человеку»: повтор после обрыва не передаст второй раз. */
    private var salt = UUID.randomUUID().toString()

    /** Начатый выбор для того же человека продолжается. */
    fun start(id: String) { if (person != id) { person = id; picks = emptyMap(); forgetMessage() } }
    fun pick(tasks: List<Long>, who: Long) { if (step == null) { picks = picks + tasks.associateWith { who }; failed = emptyList() } }
    fun forgetMessage() { failed = emptyList(); notice = null }

    fun key(task: ForemanApplication, to: Long): String = UUID.nameUUIDFromBytes("$salt:${task.id}:${task.version}:$to".toByteArray()).toString()

    /** Каждая заявка — отдельное назначение: одна не прошла, остальные уходят. Без связи останавливаемся, выбор остаётся. Ответ — сколько передано. */
    suspend fun give(list: List<Pair<ForemanApplication, Long>>, signedOut: (Exception) -> Unit, call: (ForemanApplication, Long, String) -> Unit): Int {
        if (step != null || list.isEmpty()) return 0
        forgetMessage()
        var done = 0
        val refused = mutableListOf<String>()
        try {
            for ((index, item) in list.withIndex()) {
                val (task, to) = item
                step = index + 1
                try {
                    askServer { call(task, to, key(task, to)) }
                    done++; picks = picks - task.id
                } catch (failure: CancellationException) {
                    throw failure
                } catch (failure: WorkerApiException) {
                    if (failure.status == 401) { signedOut(failure); return done }
                    refused += "${task.publicNumber}: ${failure.message}"
                } catch (_: IOException) {
                    refused += "${task.publicNumber}: сервер не ответил, она могла уже перейти. Остальные не отправлены, выбор сохранён."
                    break
                }
            }
        } finally {
            step = null; changes++
            failed = refused
            if (done > 0) notice = "Передано заявок: $done."
        }
        return done
    }

    fun forget() { held.clear(); forgetMessage() }
    fun clear() { forget(); person = ""; picks = emptyMap(); salt = UUID.randomUUID().toString() }

    fun look(): Any = listOf(held.value?.map { it.person.id to it.tasks.size }, held.error, failed, notice)

    fun toJson(): JSONObject = JSONObject().put("person", person).put("salt", salt).put("picks", JSONObject().apply { picks.forEach { (task, who) -> put(task.toString(), who) } })

    fun restore(json: JSONObject) {
        person = json.getString("person"); salt = json.getString("salt")
        val saved = json.getJSONObject("picks")
        picks = saved.keys().asSequence().associate { it.toLong() to saved.getLong(it) }
    }
}

private const val EVERY_MS = 60_000L

/** Пока очередь на экране, сведения об отсутствующих обновляются сами, как в панели. */
@Composable
internal fun KeepAway(on: Boolean, state: AwayState, source: () -> AwaySource, onSignedOut: (Exception) -> Unit, signInOpen: Boolean = true) {
    val owner = LocalLifecycleOwner.current
    // Вход подтвердили: спрашиваем заново сразу, а не через минуту.
    if (on) LaunchedEffect(owner, state.changes, signInOpen) {
        while (true) {
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) state.held.load(onSignedOut, quiet = state.held.value != null || state.held.error != null) { source().held() }
            delay(EVERY_MS)
        }
    }
}
