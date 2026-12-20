package ru.urbelyx.app.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import ru.urbelyx.app.model.NewTask
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskStatus

/**
 * Живая цепочка на ТЕСТОВОМ сервере теми же запросами, что шлёт приложение: начальник участка и работник одной службы.
 * Создаёт только свои задачи «ТЕСТ приложения, не выполнять» и в конце отменяет незакрытые. Чужие задачи не трогает.
 * Учётки — из переменных окружения: URBELYX_LIVE_URL и для каждой роли либо готовый ключ сессии (LIVE_CHIEF_TOKEN,
 * LIVE_WORKER_TOKEN — его выдаёт ядро серверной командой), либо LIVE_*_LOGIN/PASSWORD;
 * без них тест пропускается. Пароли не печатаются.
 */
class LiveChainTest {
    private fun env(name: String) = System.getenv(name)?.takeIf { it.isNotBlank() }
    private val url = env("URBELYX_LIVE_URL")
    private val api by lazy { PlatformApi(url!!, "live-test") }

    private fun signIn(prefix: String): String {
        env("LIVE_${prefix}_TOKEN")?.let { return it }
        val login = env("LIVE_${prefix}_LOGIN")!!
        val session = api.login(login, env("LIVE_${prefix}_PASSWORD")!!)
        check(!session.mustChangePassword) { "$login: пароль временный — сначала войдите в приложении (LiveSignInTest)" }
        return session.token
    }

    @Test fun chiefAndWorkerChain() {
        val ready = { role: String -> env("LIVE_${role}_TOKEN") != null || env("LIVE_${role}_LOGIN") != null }
        assumeTrue("Нет параметров живой проверки", url != null && ready("CHIEF") && ready("WORKER"))
        val chief = signIn("CHIEF"); val worker = signIn("WORKER")
        val chiefMe = api.me(chief); val workerMe = api.me(worker)
        val serviceId = chiefMe.memberships.firstOrNull()?.serviceId ?: error("У начальника нет службы")
        val made = mutableListOf<Task>()
        try {
            val first = create(chief, serviceId).also { made += it }
            val second = create(chief, serviceId).also { made += it }
            println("LIVE: тестовые задачи №${first.number} и №${second.number}")

            // Поиск по номеру и числа вкладок.
            assertTrue(api.tasks(chief, TaskFilter(q = first.number.toString())).items.any { it.id == first.id })
            assertTrue(api.counts(chief).open >= 2)

            // Назначение по нагрузке → работник: начать, выполнить → вернуть → выполнить → подтвердить.
            assertTrue("Работника нет в нагрузке службы", api.workload(chief, serviceId).any { it.personId == workerMe.userId })
            var t = api.assign(chief, first.id, workerMe.userId, Act(first.version))
            assertTrue(api.tasks(worker, TaskFilter(statuses = TaskFilter.OPEN, assigneeId = workerMe.userId)).items.any { it.id == t.id })
            t = api.start(worker, t.id, Act(t.version))
            t = api.complete(worker, t.id, "тест", Act(t.version))
            t = api.giveBack(chief, t.id, "тест возврата", Act(t.version))
            assertEquals(TaskStatus.ASSIGNED, t.status)
            assertEquals("тест возврата", t.returnReason)
            t = api.complete(worker, t.id, "тест после возврата", Act(t.version))
            t = api.confirm(chief, t.id, Act(t.version))
            assertEquals(TaskStatus.CLOSED, t.status)
            val actions = api.history(chief, t.id).map { it.action }
            assertTrue("История: $actions", actions.containsAll(listOf("created", "assign", "start", "complete", "return", "confirm")))

            // Повтор с тем же ключом — без дубля; старая версия с новым ключом — «уже изменили».
            val once = Act(second.version)
            val a = api.assign(chief, second.id, workerMe.userId, once)
            val b = api.assign(chief, second.id, workerMe.userId, once)
            assertEquals(a.version, b.version)
            val stale = runCatching { api.assign(chief, second.id, workerMe.userId, Act(second.version)) }.exceptionOrNull()
            assertTrue("Ждали 409 stale_version, получили $stale", stale is ApiError && stale.staleVersion)

            // Закрыть без выезда: консультация.
            val closed = api.resolve(chief, second.id, "consultation", "тест: консультация", Act(a.version))
            assertEquals(TaskStatus.CLOSED, closed.status)
            assertEquals("consultation", closed.resolution)
        } finally {
            made.forEach { m ->
                runCatching {
                    val now = api.task(chief, m.id)
                    if (now.status.open) api.cancel(chief, m.id, "тест приложения", Act(now.version))
                }
            }
            // Выданный ключ не закрываем — он короткий и истечёт сам; ключ после входа по паролю закрываем.
            if (env("LIVE_CHIEF_TOKEN") == null) runCatching { api.logout(chief) }
            if (env("LIVE_WORKER_TOKEN") == null) runCatching { api.logout(worker) }
        }
    }

    /** Своя тестовая задача в службе начальника: дом из его участка, вид работ без другой службы. */
    private fun create(token: String, serviceId: String): Task {
        val house = listOf("ул", "пр", "Сибай").asSequence().flatMap { api.houses(token, it, 100).asSequence() }
            .firstOrNull { it.serviceId == serviceId } ?: error("Не нашли дом участка")
        val type = api.workTypes(token).firstOrNull { !it.notification && (it.serviceId == null || it.serviceId == serviceId) }
            ?: error("Нет подходящего вида работ")
        val task = api.createTask(token, NewTask(type.id, "ТЕСТ приложения, не выполнять", null, house.id, house.addressText, null, null, null))
        check(task.serviceId == serviceId) { "Задача №${task.number} ушла в другую службу" }
        return task
    }
}
