package ru.urbelyx.staff.demo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class DemoRole(val label: String) {
    EXECUTOR("Исполнитель ЖЭУ"),
    MASTER("Мастер ЖЭУ"),
    DISPATCHER("Оператор АДС"),
    MANAGER("Начальник подразделения"),
}

enum class DemoArea(val label: String) {
    HOME("Обзор"), WORK("Работа"), OBJECTS("Объекты"), MESSAGES("Сообщения"), MORE("Ещё"),
}
enum class MorePage(val label: String) { NOTICES("Уведомления"), SYNC("Синхронизация"), PROFILE("Профиль") }

data class DemoWork(
    val id: String,
    val title: String,
    val address: String,
    val status: String,
    val assignee: String,
    val kind: String,
    val deadline: String,
    val overdue: Boolean = false,
    val updatedOrder: Int,
)

data class DemoOperation(
    val id: Int,
    val title: String,
    val conflict: Boolean = false,
    val workId: String? = null,
    val targetStatus: String? = null,
)
data class DemoHouse(val id: String, val address: String)
data class DemoInspection(val id: Int, val houseId: String, val room: String, val result: String)
data class DemoDefect(val id: Int, val houseId: String, val title: String)
data class DemoMessage(val from: String, val text: String, val unread: Boolean)
data class DemoEvent(val time: String, val text: String)

data class DemoSnapshot(
    val role: DemoRole = DemoRole.EXECUTOR,
    val area: DemoArea = DemoArea.HOME,
    val online: Boolean = true,
    val works: List<DemoWork> = seedWorks(),
    val houses: List<DemoHouse> = listOf(
        DemoHouse("house-12", "ул. Лесная, 12"),
        DemoHouse("house-8", "ул. Мира, 8"),
        DemoHouse("house-4", "ул. Садовая, 4, корпус 2, литера А"),
    ),
    val selectedWorkId: String? = null,
    val morePage: MorePage? = null,
    val operations: List<DemoOperation> = emptyList(),
    val inspections: List<DemoInspection> = listOf(DemoInspection(1, "house-12", "Подъезд 1, этаж 3", "Проверено 28 октября")),
    val defects: List<DemoDefect> = emptyList(),
    val messages: List<DemoMessage> = listOf(
        DemoMessage("Диспетчерская", "Проверьте доступ к подвальному помещению перед выездом.", true),
        DemoMessage("Мастер участка", "Бригада будет на адресе после 14:00.", true),
        DemoMessage("Система", "Смена на сегодня подтверждена.", false),
    ),
    val unreadNotices: Int = 2,
    val events: List<DemoEvent> = listOf(DemoEvent("09:12", "Заявка назначена исполнителю")),
    val notice: String? = null,
    val loadFailure: String? = null,
)

/** In-memory, synthetic-only data adapter. It has no network or server dependencies. */
class SyntheticDemoRepository {
    var state by mutableStateOf(DemoSnapshot())
        private set

    fun navigate(area: DemoArea) { state = state.copy(area = area, selectedWorkId = null, morePage = null, notice = null) }
    fun selectRole(role: DemoRole) { state = state.copy(role = role, area = DemoArea.HOME, selectedWorkId = null, morePage = null, notice = null) }
    fun openMore(page: MorePage) { state = state.copy(area = DemoArea.MORE, morePage = page, selectedWorkId = null, notice = null) }
    fun back() {
        state = when {
            state.selectedWorkId != null -> state.copy(selectedWorkId = null, notice = null)
            state.morePage != null -> state.copy(morePage = null, notice = null)
            else -> state.copy(area = DemoArea.HOME, notice = null)
        }
    }
    fun openWork(id: String) { state = state.copy(area = DemoArea.WORK, selectedWorkId = id, morePage = null, notice = null) }

    fun startWork(id: String) = mutateWork(id, "В работе", "Исполнитель начал работу по $id")
    fun submitReport(id: String) = mutateWork(id, "На проверке", "Учебный отчёт по $id ожидает проверки.")
    fun assign(id: String) {
        val target = state.works.find { it.id == id } ?: return
        val newAssignee = if (target.assignee == "Алексей Петров") "Мария Иванова" else "Алексей Петров"
        state = state.copy(works = replaceWork(target.copy(assignee = newAssignee, updatedOrder = nextWorkOrder())), notice = "Исполнитель назначен: $newAssignee")
        enqueue("Назначение $id → $newAssignee")
    }
    fun routeAppeal(id: String) = mutateWork(id, "Передано в ЖЭУ", "Обращение $id передано в подразделение")
    fun review(id: String, accept: Boolean) = mutateWork(id, if (accept) "Принята диспетчером" else "На доработке", if (accept) "Результат принят. Заявка закрыта." else "Результат возвращён на доработку.")

    fun addInspection(houseId: String) {
        val number = state.inspections.size + 1
        val house = state.houses.firstOrNull { it.id == houseId } ?: return
        state = state.copy(
            inspections = listOf(DemoInspection(number, houseId, "Подъезд 2, этаж 1", "Черновик осмотра")) + state.inspections,
            notice = "Черновик осмотра добавлен: ${house.address}",
        )
        enqueue("Черновик осмотра #$number · ${house.address}")
    }
    fun addDefect(houseId: String) {
        val house = state.houses.firstOrNull { it.id == houseId } ?: return
        val defect = DemoDefect(state.defects.size + 1, houseId, "Неисправность освещения")
        state = state.copy(defects = listOf(defect) + state.defects, notice = "Дефект сохранён: ${house.address}")
        enqueue("${defect.title} · ${house.address}")
    }
    fun sendMessage(text: String) {
        if (text.isBlank()) return
        state = state.copy(messages = listOf(DemoMessage("Вы", text.trim(), false)) + state.messages, notice = "Сообщение добавлено в учебный диалог.")
        enqueue("Сообщение в учебном диалоге")
    }
    fun markAllRead() { state = state.copy(unreadNotices = 0, notice = "Учебные уведомления отмечены прочитанными.") }
    fun setOnline(value: Boolean) { state = state.copy(online = value, notice = if (value) "В учебном режиме связь доступна." else "Учебный режим: нет связи.") }
    fun simulateConflict() {
        val first = state.operations.firstOrNull() ?: run { enqueue("Изменение офлайн"); state.operations.first() }
        state = state.copy(operations = state.operations.map { if (it.id == first.id) it.copy(conflict = true) else it }, notice = "Заявка изменилась. Проверьте её перед повтором.")
    }
    fun resolveConflict(keepDraft: Boolean) {
        state = state.copy(
            operations = if (keepDraft) state.operations.map { if (it.conflict) it.copy(conflict = false) else it } else state.operations.filterNot { it.conflict },
            notice = if (keepDraft) "Черновик сохранён в учебном сценарии и доступен для повтора." else "Действие удалено из учебной очереди.",
        )
    }
    fun sync() {
        if (!state.online) { state = state.copy(notice = "Нет связи. Действия останутся до восстановления сети."); return }
        if (state.operations.any { it.conflict }) { state = state.copy(notice = "Сначала проверьте изменившуюся заявку."); return }
        val count = state.operations.size
        var order = nextWorkOrder()
        val syncedWorks = state.works.map { work ->
            state.operations.firstOrNull { it.workId == work.id && it.targetStatus != null }?.let { work.copy(status = it.targetStatus!!, updatedOrder = order++) } ?: work
        }
        state = state.copy(works = syncedWorks, operations = emptyList(), notice = "Учебная очередь обработана: $count действий.")
    }
    fun reset() { state = DemoSnapshot(notice = "Учебные данные сброшены.") }
    fun simulateLoadFailure() { state = state.copy(loadFailure = "Не удалось обновить рабочую очередь. Проверьте связь и повторите попытку.", notice = null) }
    fun retryLoad() { state = state.copy(loadFailure = null, notice = "Очередь обновлена.") }
    fun showEmptyQueue() { state = state.copy(works = emptyList(), loadFailure = null, notice = "В очереди пока нет заявок.") }
    fun restoreQueue() { state = state.copy(works = seedWorks(), loadFailure = null, notice = "Учебная очередь восстановлена.") }

    private fun mutateWork(id: String, status: String, message: String) {
        val work = state.works.find { it.id == id } ?: return
        state = state.copy(works = replaceWork(work.copy(status = if (state.online) status else "Ожидает отправки", updatedOrder = (state.works.maxOfOrNull { it.updatedOrder } ?: 0) + 1)), notice = message)
        enqueue(message, workId = id, targetStatus = status)
    }
    private fun replaceWork(updated: DemoWork) = state.works.map { if (it.id == updated.id) updated else it }
    private fun nextWorkOrder() = (state.works.maxOfOrNull { it.updatedOrder } ?: 0) + 1
    private fun enqueue(title: String, workId: String? = null, targetStatus: String? = null) {
        if (!state.online) state = state.copy(operations = state.operations + DemoOperation((state.operations.maxOfOrNull { it.id } ?: 0) + 1, title, workId = workId, targetStatus = targetStatus))
        state = state.copy(events = listOf(DemoEvent("сейчас", title)) + state.events)
    }
}

private fun seedWorks() = listOf(
    DemoWork("DEMO-104", "Не горит свет в подъезде", "ул. Лесная, 12 • подъезд 2", "Назначена", "Алексей Петров", "Заявка", "Сегодня, 16:00", updatedOrder = 4),
    DemoWork("DEMO-117", "Протечка на стояке", "ул. Мира, 8 • кв. 41", "В работе", "Алексей Петров", "Заявка", "Сегодня, 13:30", overdue = true, updatedOrder = 3),
    DemoWork("DEMO-203", "Проверить доводчик двери", "ул. Садовая, 4 • подъезд 1", "На проверке", "Алексей Петров", "Поручение", "Завтра, 10:00", updatedOrder = 5),
    DemoWork("DEMO-220", "Обращение: шум в вентиляции", "ул. Заречная, 3 • кв. 22", "Новое", "Оператор АДС", "Обращение", "Сегодня, 18:00", updatedOrder = 2),
    DemoWork("DEMO-231", "Насосная проверена", "ул. Лесная, 12 • подвал", "Принята диспетчером", "Алексей Петров", "Поручение", "Обновлено сегодня", updatedOrder = 6),
    DemoWork("DEMO-245", "Проверить автоматику въездных ворот после аварийного отключения", "ул. Садовая, 4, корпус 2 • въезд", "Назначена", "Не назначено", "Заявка", "Сегодня, 17:30", updatedOrder = 1),
    DemoWork("DEMO-249", "Повторный отчёт: прочистка стока", "ул. Мира, 8 • подвал", "На доработке", "Алексей Петров", "Поручение", "Просрочено · сегодня", overdue = true, updatedOrder = 7),
)
