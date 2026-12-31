package ru.urbelyx.staff.network

import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * «Кто я» (`GET /me`) для каждого ключа входа — запрашивается один раз, потом берётся из памяти.
 * Права ядра переводятся в возможности, по которым экраны приложения решают, что показать.
 */
internal object CoreSessions {
    private val cache = ConcurrentHashMap<String, JSONObject>()

    fun me(http: CoreHttp, token: String): JSONObject = cache[token] ?: http.json("GET", "/me", token).also { cache[token] = it }

    /** Права заново: пока приложение открыто, могло начаться или закончиться замещение либо смениться должность. */
    fun fresh(http: CoreHttp, token: String): JSONObject = http.json("GET", "/me", token).also { cache[token] = it }

    fun forget(token: String) { cache.remove(token) }

    /** Право ядра и его охват (own / service / org). */
    fun grants(me: JSONObject): Map<String, Set<String>> = me.optJSONArray("grants").objects()
        .groupBy({ it.optString("permission") }, { it.optString("scope") }).mapValues { it.value.toSet() }

    /** Исполнитель — только свои задачи: ни очереди службы, ни назначения. */
    fun isWorker(me: JSONObject): Boolean {
        val grants = grants(me)
        val view = grants["tasks.view"].orEmpty()
        return view.isNotEmpty() && view.all { it == "own" } && grants["tasks.assign"].isNullOrEmpty() && grants["tasks.confirm"].isNullOrEmpty()
    }

    /** Возможности старого приложения из прав ядра. */
    fun capabilities(me: JSONObject): Set<String> {
        val grants = grants(me)
        fun wide(permission: String) = grants[permission].orEmpty().any { it == "service" || it == "org" }
        return buildSet {
            if (wide("tasks.view")) { add("queue.read"); add("application.read"); add("application.history.read") }
            // Сводка директора (GET /signals/digest): просмотр заявок по всей организации.
            if ("org" in grants["tasks.view"].orEmpty()) add("signals.digest")
            // Все службы одной очередью: только тем, кому ядро и так отдаёт заявки всей организации (диспетчер, директор).
            if ("org" in grants["tasks.view"].orEmpty()) add("queue.all_services")
            if (grants.containsKey("tasks.assign")) add("application.update")
            // Мастер делает и свои заявки: «Начать» и «Выполнить» у назначенной на него.
            if (grants.containsKey("tasks.complete")) add("application.work")
            if (grants.containsKey("tasks.confirm")) add("application.completion_review")
            if (grants.containsKey("tasks.resolve")) add("application.exception_close")
            if (grants.containsKey("people.manage")) add("workers.manage")
            // «На связи», отпуск и больничный ведёт тот, кто ведёт график: и мастер, хотя сотрудниками он не управляет.
            if (wide("duty.manage")) add("workers.schedule")
            // Просит о передаче начальник службы или заместитель. Диспетчер (вся организация) не просит, а решает споры.
            if ("service" in grants["tasks.handover"].orEmpty()) add("application.handover")
            // Без согласия другой службы передаёт только диспетчер: право на всю организацию.
            if ("org" in grants["tasks.handover"].orEmpty() && "org" in grants["tasks.assign"].orEmpty()) add("application.transfer")
            // Откладывают в своей службе мастер, начальник и заместитель. Диспетчер (вся организация) за бригаду не откладывает.
            if (listOf("tasks.assign", "tasks.confirm").any { grants[it].orEmpty().let { scopes -> "service" in scopes && "org" !in scopes } }) add("application.wait")
            if (wide("tasks.create")) add("application.create")
            if (wide("tasks.cancel")) add("application.cancel")
            // Ответ жителю (POST /tasks/{id}/resident-reply): право tasks.assign и включённая галочка организации.
            if (grants.containsKey("tasks.assign") && feature(me, "residentReplies")) add("application.resident_reply")
        }
    }

    /** Какое право ядра стоит за действием над заявкой или сотрудником. Прав несколько — достаточно любого. */
    private val PERMISSIONS = mapOf(
        "queue.read" to listOf("tasks.view"), "application.update" to listOf("tasks.assign"), "application.resident_reply" to listOf("tasks.assign"),
        "application.completion_review" to listOf("tasks.confirm"), "application.exception_close" to listOf("tasks.resolve"),
        "application.handover" to listOf("tasks.handover"), "workers.manage" to listOf("people.manage"), "workers.schedule" to listOf("duty.manage"),
        "application.create" to listOf("tasks.create"), "application.cancel" to listOf("tasks.cancel"),
        "application.wait" to listOf("tasks.assign", "tasks.confirm"),
    )

    /**
     * Службы, где действует право с охватом «служба»: список прислало ядро (`serviceIds`, договор 0.52.0), сами не выводим.
     * Мастер одной службы бывает работником в другой: там у него только свои заявки. Права «своё» и «вся организация» сюда не входят.
     */
    fun serviceRights(me: JSONObject): Map<String, Set<Long>> {
        val byPermission = me.optJSONArray("grants").objects().filter { it.optString("scope") == "service" }.associate { grant ->
            val ids = grant.optJSONArray("serviceIds")
            grant.optString("permission") to (0 until (ids?.length() ?: 0)).map { CoreIds.number(ids!!.getString(it)) }.toSet()
        }
        return PERMISSIONS.mapNotNull { (capability, permissions) ->
            permissions.mapNotNull { byPermission[it] }.takeIf { it.isNotEmpty() }?.let { capability to it.flatten().toSet() }
        }.toMap()
    }

    /** Галочки организации из `GET /me` → `features` (договор 0.25.1). Нет поля — выключено. */
    fun feature(me: JSONObject, name: String): Boolean = me.optJSONObject("features")?.optBoolean(name, false) == true

    /** Разделы: «Исполнители» — при праве смотреть сотрудников. */
    fun modules(me: JSONObject): List<StaffModule> {
        val grants = grants(me)
        return buildList {
            if (grants.containsKey("people.view") || grants.containsKey("people.manage")) {
                add(StaffModule("workers", 1, buildSet { add("workers.read"); if (grants.containsKey("people.manage")) add("workers.manage") }))
            }
            // «Архив» (закрытые и отменённые задачи): видят те, кто смотрит задачи службы или всей организации.
            if (grants["tasks.view"].orEmpty().any { it == "service" || it == "org" }) add(StaffModule(CoreArchive.ID, 1, setOf("application.archive.read"), title = "Архив", icon = "archive", order = 60, screen = "view"))
            // «Должники» (GET /debts/premises): право debts.view; рисуется универсальным экраном раздела (CoreDebts).
            if (grants.containsKey("debts.view")) add(StaffModule(CoreDebts.ID, 1, setOf("debts.read"), title = "Должники", icon = "money", order = 50, screen = "view"))
            // «Жители» (GET /accounts): право accounts.view; привязки из бота решает тот, у кого accounts.confirm.
            if (grants.containsKey("accounts.view")) add(StaffModule(CoreAccounts.ID, 1, buildSet { add("accounts.read"); if (grants.containsKey("accounts.confirm")) add("accounts.confirm") },
                title = "Жители", icon = "people", order = 40, screen = "panel"))
            // «Отключения» (GET /outages): право outages.view. Завести может тот, кому это назначено; что можно с готовой записью, говорит сама запись (can).
            if (grants.containsKey("outages.view")) add(StaffModule(CoreOutages.ID, 1, buildSet {
                add("outages.read")
                if (grants.containsKey("outages.register")) add("outages.register")
                if (grants.containsKey("tasks.view")) add("outages.notices")
                // Связывает обращение с отключением и отдаёт его на ремонт диспетчер: те же права, что в панели.
                if (grants.containsKey("tasks.resolve")) add("outages.link")
                if (grants.containsKey("tasks.assign")) add("outages.repair")
            }, title = "Отключения", icon = "megaphone", order = 42, screen = "panel"))
            // «Журнал» (GET /journal): начальник видит записи своих служб, директор, кадры и администратор — всей организации.
            if (grants.containsKey("journal.view")) add(StaffModule(CoreJournal.ID, 1, buildSet { add("journal.read"); if ("org" in grants["journal.view"].orEmpty()) add("journal.all") }, title = "Журнал", icon = "archive", order = 80, screen = "panel"))
            // «Замещения» (GET /services/{id}/responsible): право services.view. Исполнителю раздел не показываем: назначать ему нечего.
            if (grants.containsKey("services.view") && !isWorker(me)) add(StaffModule(CoreStandIns.ID, 1, buildSet {
                add("standins.read")
                if ("org" in grants["standins.manage"].orEmpty()) add("standins.all")
            }, title = "Замещения", icon = "people", order = 44, screen = "panel"))
            // «Заявки отсутствующих»: те же три права, что у полосы над заявками в панели.
            if (listOf("tasks.assign", "people.view", "services.view").all(grants::containsKey)) add(StaffModule(CoreAway.ID, 1, setOf("away.read"), title = "Заявки отсутствующих", icon = "people", order = 38, screen = "panel"))
            // Подсказки ИИ (GET /ai/suggestions, решение — tasks.assign): галочка организации aiSuggestions.
            if (grants.containsKey("tasks.assign") && feature(me, "aiSuggestions")) add(StaffModule("ai", 1, setOf("ai.read")))
        }
    }
}
