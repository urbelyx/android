package ru.urbelyx.staff.work

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import ru.urbelyx.staff.design.StaffArea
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
internal fun assigneesDepartment(application: ru.urbelyx.staff.network.ForemanApplication, selected: Long?): Long? = application.departmentId ?: selected
