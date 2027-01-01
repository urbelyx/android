package ru.urbelyx.staff.network

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.io.IOException
import java.util.UUID

data class WorkerSession(val token: String, val login: String, val displayName: String)

data class WorkerApplication(
    val id: Long,
    val publicNumber: String,
    val topic: String,
    val priority: String,
    val status: String,
    val address: String,
    val description: String,
    val dueAt: String,
    val departmentName: String,
    val departmentPhone: String,
    val completionReportState: String,
    val completionResult: String,
    val createdAt: String,
    val updatedAt: String,
    /** Задача электромонтёру (отключить / подключить), если заявка выдана по реестру должников. */
    val fieldWork: FieldWork? = null,
    /** Что исправить: причина, с которой отчёт вернули на доработку (Core отдаёт только для возвращённого отчёта). */
    val completionReviewNote: String = "",
    /** Заявка пришла из чата жителя: у неё может быть переписка. У сохранённой на телефоне копии — всегда «нет». */
    val residentReachable: Boolean = false,
    /** Содержание заявки, каким его видит работник (CoreTasks.seen). Пусто — копия сохранена прежней версией приложения. */
    val seenContent: String = "",
    /** Телефон жителя: ядро отдаёт его, только пока заявка у этого работника. До принятия и после передачи — пусто. */
    val residentPhone: String = "",
    /** Отложена с причиной и днём возврата; null — не ждёт. */
    val wait: TaskWait? = null,
    /** Работу делает другая организация, заявка при этом открыта: результат проверяем мы. Пусто — делаем сами. */
    val partner: String = "",
    /** Почему заявку передали в эту службу. Пусто — не передавали. У сохранённой на телефоне копии пусто. */
    val transferReason: String = "",
)

data class WorkerAttachment(val id: Long, val url: String, val clientOperationId: String? = null)
data class WorkerPhotoUploadResult(val attachmentId: Long, val replayed: Boolean)
data class ApplicationDetails(
    val application: WorkerApplication, val attachments: List<WorkerAttachment>,
    /** Какие опасности назвали и ещё не закончили: название и места, как в сигнале. */
    val dangers: List<String> = emptyList(),
    /** Чем закончилась авария; пусто — её не было или она идёт. */
    val dangerEnds: List<DangerEnd> = emptyList(),
)

/**
 * Запросы исполнителя к ядру новой платформы (договор `urbelyx/api`). Методы и данные — прежние,
 * чтобы экраны и офлайн-очередь работали как раньше; внутри — запросы `/tasks`, `/me` и т. п.
 */
class WorkerApi(
    private val baseUrl: String,
    private val appVersionName: String = "0.0.0",
    var onAppUpdate: ((StaffAppUpdate) -> Unit)? = null,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val http = CoreHttp(baseUrl, appVersionName, { update -> onAppUpdate?.invoke(update) }, openConnection)
    private val dangers = CoreDangers(http)
    private val tasks = CoreTasks(http)
    private val talk = CoreResidentTalk(http, tasks)
    private val offers = CoreOffers(http)

    fun login(login: String, password: String, deviceLabel: String = "Urbelyx Staff Android"): WorkerSession {
        val result = StaffAppLoginApi(baseUrl, appVersionName, onAppUpdate, openConnection).login(login, password)
        return result.workerSession ?: result.staffSession!!.let { WorkerSession(it.token, it.login, it.displayName) }
    }

    fun me(token: String): WorkerSession {
        val me = CoreSessions.me(http, token)
        // Ключ профиля на телефоне — номер сотрудника в ядре: /me логина не отдаёт.
        return WorkerSession(token, me.getString("userId"), me.optString("name"))
    }

    fun logout(token: String) { http.json("POST", "/auth/logout", token); CoreSessions.forget(token) }

    /** Привязать токен push к входу. Ядро принимает только FCM; true — ядро будет присылать уведомления. */
    fun registerPushDevice(token: String, provider: String, deviceToken: String): Boolean {
        require(provider == "fcm" || provider == "rustore") { "Неизвестный поставщик push" }
        if (provider != "fcm") return false
        http.json("PUT", "/me/device", token, JSONObject().put("provider", "fcm").put("token", deviceToken))
        return true
    }

    /** Убрать токен push этого входа (перед выходом). */
    fun unregisterPushDevice(token: String) { http.json("DELETE", "/me/device", token) }

    /** Свои открытые заявки: назначенные, в работе и ждущие проверки. Весь список: чего в нём нет, телефон считает чужим и стирает. */
    fun applications(token: String): List<WorkerApplication> {
        val me = CoreSessions.me(http, token).getString("userId")
        val query = "?assigneeId=${CoreHttp.q(me)}&status=assigned&status=in_progress&status=done&sort=due"
        return tasks.listAll(token, query).first.map(CoreTasks::toWorker)
    }

    /** Заявки, которые мне предложили и на которые я ещё не ответил, и свободные, которые я могу взять сам. */
    fun offers(token: String): List<WorkerOffer> = offers.list(token)

    /** Принять: кто первым — за тем заявка. Уже взял другой — 409 с понятным текстом ядра. */
    fun acceptOffer(token: String, offer: WorkerOffer, operationId: String): WorkerApplication =
        CoreTasks.toWorker(offers.accept(token, offer, operationId))

    /** Отказаться; ответ — предложения, которые остались. */
    fun declineOffer(token: String, offer: WorkerOffer, reason: OfferDeclineReason, operationId: String): List<WorkerOffer> =
        offers.decline(token, offer, reason, operationId)

    fun application(token: String, id: Long): ApplicationDetails {
        val task = tasks.get(token, id)
        val photos = http.json("GET", "/tasks/${task.getString("id")}/photos", token).optJSONArray("items").objects()
        val application = CoreTasks.toWorker(task)
        return ApplicationDetails(
            application,
            photos.map { photo ->
                val photoId = photo.getString("id")
                WorkerAttachment(CoreIds.number(photoId), "${http.root}/tasks/${task.getString("id")}/photos/$photoId")
            },
            dangers.active(token, task), dangers.ended(token, task),
        )
    }

    /** Переписка с жителем по заявке; null — её нет. Исполнитель только читает. */
    fun residentTalk(token: String, id: Long): ResidentTalk? = talk.load(token, id)

    fun residentPhoto(token: String, id: Long, photoId: String, small: Boolean): ByteArray = talk.photo(token, id, photoId, small)

    fun start(token: String, id: Long, operationId: String): WorkerApplication =
        CoreTasks.toWorker(tasks.act(token, id, "start", JSONObject(), operationId))

    /** Отложить свою заявку с причиной до дня [until] или изменить этот день. Срок заявки не двигается. */
    fun waitTask(token: String, id: Long, reason: WaitReason, until: String, note: String, operationId: String): WorkerApplication =
        CoreTasks.toWorker(tasks.wait(token, id, reason, until, note, operationId, null))

    /** «Продолжить»: заявка больше не ждёт. */
    fun resumeTask(token: String, id: Long, operationId: String): WorkerApplication = CoreTasks.toWorker(tasks.resume(token, id, operationId, null))

    fun uploadPhoto(token: String, id: Long, operationId: String, mimeType: String, bytes: ByteArray): WorkerPhotoUploadResult {
        require(mimeType in setOf("image/jpeg", "image/png")) { "Нужен снимок JPEG или PNG" }
        val ref = tasks.ref(token, id)
        val json = http.json("POST", "/tasks/${ref.id}/photos", token, idempotencyKey = operationId, contentType = mimeType, rawBody = bytes)
        return WorkerPhotoUploadResult(CoreIds.number(json.getString("id")), replayed = false)
    }

    fun complete(token: String, id: Long, operationId: String, result: String, fieldResult: FieldResult? = null): WorkerApplication {
        val body = JSONObject().put("note", result).apply { fieldResult?.let { put("fieldResult", it.toJson()) } }
        return CoreTasks.toWorker(tasks.act(token, id, "complete", body, operationId))
    }

    /**
     * Промежуточный отчёт: запись к задаче, статус не меняется. [taskId] — UUID, запомненный с карточкой: заявку могли передать,
     * и по номеру прежний исполнитель её уже не найдёт, а дописать вправе. Ответ — свежая карточка; null — запись принята, но
     * карточку прочитать не вышло: это не повод считать запись неотправленной.
     */
    fun reportProgress(token: String, id: Long, operationId: String, report: String, taskId: String = "", composedAt: Long? = null): WorkerApplication? {
        val task = taskId.ifBlank { tasks.ref(token, id).id }
        val body = JSONObject().put("text", report)
        // Запись могла ждать связи: по двум временам одних и тех же часов ядро узнает, когда её сделали на самом деле.
        composedAt?.let { body.put("composedAt", Instant.ofEpochMilli(it).toString()).put("sentAt", Instant.ofEpochMilli(maxOf(it, System.currentTimeMillis())).toString()) }
        http.json("POST", "/tasks/$task/notes", token, body, operationId)
        return try {
            CoreTasks.toWorker(tasks.get(token, id))
        } catch (_: WorkerApiException) { null } catch (_: IOException) { null }
    }
}

/** Ошибка ядра: [status] HTTP, [code] — код договора (`stale_version`, `forbidden`…), пусто у старых ответов.
 * [dangerHeard]: отказано, но слова об опасности ядро сохранило и людей позвало — сказать об этом обязательно. */
class WorkerApiException(val status: Int, override val message: String, val code: String = "", val dangerHeard: Boolean = false, /** Ответ целиком, если в отказе есть подробности. */ internal val body: org.json.JSONObject? = null) : Exception(message) {
    /** Заявку передали другому исполнителю или в другую службу; [message] говорит, кому и кто решил. */
    val isApplicationTransferred: Boolean get() = status == 404 && code in setOf(APPLICATION_TRANSFERRED, TASK_TRANSFERRED)

    /**
     * Закрыт сам вход, а не это действие: телефон ждёт подтверждения начальника, нужен второй шаг или новый пароль.
     * `/me` при этом отвечает, поэтому отличить можно только по коду. Сохранённое на телефоне ждёт, отказанным не считается.
     */
    val signInClosed: Boolean get() = status == 403 && code in SIGN_IN_CLOSED

    /** Что ядро сказало о словах про опасность. Свой текст вместо [message] обязан это повторить: людей позвали или, наоборот, нужно написать ещё раз. */
    val aboutDanger: String? get() = when { dangerHeard -> HEARD; HEARD_BEFORE in message -> "$HEARD_BEFORE."; else -> null }

    companion object {
        /** Повтор уже разобранных слов, а опасность с тех пор сняли: заново ядро не зовёт. */
        const val HEARD_BEFORE = "По этим словам людей уже вызывали, и опасность сняли. Если она есть сейчас, напишите о ней ещё раз"
        const val HEARD = "Слова об опасности сохранены в заявке, сигнал об аварии отправлен."
        const val APPLICATION_TRANSFERRED = "application_transferred"
        /** Тот же случай в договоре нового ядра. */
        const val TASK_TRANSFERRED = "task_transferred"
        private val SIGN_IN_CLOSED = setOf("password_change_required", "device_approval_required", "second_factor_required")
    }
}

fun newOperationId(): String = UUID.randomUUID().toString()
