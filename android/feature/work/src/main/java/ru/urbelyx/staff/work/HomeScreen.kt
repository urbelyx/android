package ru.urbelyx.staff.work

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import ru.urbelyx.staff.design.StaffArea
import ru.urbelyx.staff.network.ALL_SERVICES
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffMobileSession

/**
 * Главный экран этого человека — «Исполнители»: заявок он по правам не видит, а сотрудников видит (администратор,
 * ответственный за сотрудников). Очередь для него не запрашиваем: ядро ответит отказом.
 */
internal fun workersAreHome(session: StaffMobileSession?): Boolean = session != null && session.hasModule("workers") &&
    session.capabilities.none { it == "queue.read" || it.startsWith("application.") }

/** На экране «Исполнители»: открыты из меню или это главный экран и не выбран «Профиль». */
internal fun workersShown(session: StaffMobileSession?, opened: Boolean, area: StaffArea): Boolean =
    session?.hasModule("workers") == true && (opened || workersAreHome(session) && area != StaffArea.MORE)

/**
 * То же для экрана. Именно состояние, а не готовое значение: шапка и содержимое держат то, что получили при первом показе
 * (так же было с кнопкой «Меню», см. rememberMenuActions), и после входа администратор видел пустую «Очередь».
 */
@Composable
internal fun rememberWorkersShown(session: () -> StaffMobileSession?, opened: () -> Boolean, area: () -> StaffArea): State<Boolean> =
    remember { derivedStateOf { workersShown(session(), opened(), area()) } }

/** Служба, чьих людей предлагать для заявки: своя у заявки; выбранная в очереди — только если ядро службу не назвало. */
internal fun assigneesDepartment(application: ru.urbelyx.staff.network.ForemanApplication, selected: Long?): Long? =
    application.departmentId ?: selected?.takeIf { it != ALL_SERVICES }

/** Можно ли смотреть все службы одной очередью: ядро отдаёт этому человеку заявки всей организации, и служб больше одной. */
internal fun seesAllServices(session: StaffMobileSession?, departments: List<StaffDepartment>): Boolean =
    departments.size > 1 && "queue.all_services" in session?.capabilities.orEmpty()

/** Какую очередь показать: выбранную; после входа диспетчеру все службы, остальным первую свою, где видна вся очередь (в другой он может быть просто работником). null — служб нет. */
internal fun queueDepartment(selected: Long?, session: StaffMobileSession?, departments: List<StaffDepartment>): Long? {
    val all = seesAllServices(session, departments)
    return selected?.takeIf { (it == ALL_SERVICES && all) || departments.any { own -> own.id == it } } ?: if (all) ALL_SERVICES
        else (departments.firstOrNull { "queue.read" in session?.capabilitiesIn(it.id).orEmpty() } ?: departments.firstOrNull())?.id
}
