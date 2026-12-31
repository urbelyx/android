package ru.urbelyx.staff.work

import ru.urbelyx.staff.design.StaffArea

/** Что делает системная кнопка «Назад» (жест от края или кнопка телефона) на текущем экране. */
internal enum class BackStep { CLOSE_SYNC_SHEET, CLOSE_MENU, CLOSE_READINESS, CLOSE_REPORT, CLOSE_STAFF_APPLICATION, CLOSE_NEW_TASK, CLOSE_SIGNALS, CLOSE_WORKER_CARD, CLOSE_WORKERS, CLOSE_SECTION_CARD, CLOSE_SECTION, CLOSE_PANEL, CLOSE_WORKER_TASK, TO_MAIN_LIST }

/**
 * Шаг назад в том же порядке, в каком WorkApp выбирает экран. `null` — открыт главный список (или экран входа):
 * тогда «Назад» сворачивает приложение, как обычно в Android. Раньше обработчика не было вовсе, и «Назад» из
 * карточки заявки, меню или окна «Отправка» сразу закрывал приложение.
 */
internal fun backStep(
    signedIn: Boolean,
    syncSheetOpen: Boolean,
    menuOpen: Boolean,
    showReadiness: Boolean,
    area: StaffArea,
    staffApplicationOpen: Boolean,
    workersOpen: Boolean,
    workerCardOpen: Boolean,
    workerTaskOpen: Boolean,
    sectionOpen: Boolean = false,
    sectionCardOpen: Boolean = false,
    reportOpen: Boolean = false,
    signalsOpen: Boolean = false,
    newTaskOpen: Boolean = false,
    panelOpen: Boolean = false,
): BackStep? = when {
    !signedIn -> null
    syncSheetOpen -> BackStep.CLOSE_SYNC_SHEET
    menuOpen -> BackStep.CLOSE_MENU
    reportOpen -> BackStep.CLOSE_REPORT
    staffApplicationOpen -> BackStep.CLOSE_STAFF_APPLICATION
    newTaskOpen -> BackStep.CLOSE_NEW_TASK
    signalsOpen -> BackStep.CLOSE_SIGNALS
    panelOpen -> BackStep.CLOSE_PANEL
    sectionOpen && sectionCardOpen -> BackStep.CLOSE_SECTION_CARD
    sectionOpen -> BackStep.CLOSE_SECTION
    workersOpen && workerCardOpen -> BackStep.CLOSE_WORKER_CARD
    workersOpen -> BackStep.CLOSE_WORKERS
    workerTaskOpen -> BackStep.CLOSE_WORKER_TASK
    area == StaffArea.MORE && showReadiness -> BackStep.CLOSE_READINESS
    area != StaffArea.HOME && area != StaffArea.WORK -> BackStep.TO_MAIN_LIST
    else -> null
}
