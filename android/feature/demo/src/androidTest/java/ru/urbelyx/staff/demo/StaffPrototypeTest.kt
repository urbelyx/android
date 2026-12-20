package ru.urbelyx.staff.demo

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class StaffPrototypeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun executorCanStartWorkAndSubmitReport() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithTag("work_list").performScrollToNode(hasTestTag("work_DEMO-104"))
        compose.onNodeWithTag("work_DEMO-104").performClick()
        compose.onNodeWithTag("work_detail_list").performScrollToNode(hasTestTag("demo_start"))
        compose.onNodeWithTag("demo_start").performClick()
        compose.onNode(hasText("В работе")).performScrollTo()
        compose.onNode(hasText("В работе")).assertIsDisplayed()
        compose.onNodeWithTag("work_detail_list").performScrollToNode(hasTestTag("demo_report_field"))
        compose.onNodeWithTag("demo_report_field").performTextInput("Осветительный прибор заменён")
        compose.onNodeWithTag("work_detail_list").performScrollToNode(hasTestTag("demo_submit_report"))
        compose.onNodeWithTag("demo_submit_report").performClick()
        compose.onNodeWithTag("work_detail_list").performScrollToIndex(0)
        compose.onNodeWithText("К очереди", substring = true).performClick()
        assertTrue(compose.onAllNodesWithText("На проверке").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun masterCanReassignSyntheticWork() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Мастер ЖЭУ").performClick()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithTag("work_list").performScrollToNode(hasTestTag("work_DEMO-104"))
        compose.onNodeWithTag("work_DEMO-104").performClick()
        compose.onNodeWithTag("work_detail_list").performScrollToNode(hasTestTag("demo_assign"))
        compose.onNodeWithTag("demo_assign").performClick()
        compose.onNodeWithText("Исполнитель назначен: Мария Иванова").assertIsDisplayed()
    }

    @Test
    fun executorQueueDoesNotShowWorkReassignedToAnotherPerson() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Мастер ЖЭУ").performClick()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithTag("work_list").performScrollToNode(hasTestTag("work_DEMO-104"))
        compose.onNodeWithTag("work_DEMO-104").performClick()
        compose.onNodeWithTag("work_detail_list").performScrollToNode(hasTestTag("demo_assign"))
        compose.onNodeWithTag("demo_assign").performClick()
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Исполнитель ЖЭУ").performClick()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onAllNodesWithText("DEMO-104").assertCountEquals(0)
    }

    @Test
    fun dispatcherCanAcceptAReportedResult() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Оператор АДС").performClick()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithTag("work_list").performScrollToNode(hasTestTag("work_DEMO-203"))
        compose.onNodeWithTag("work_DEMO-203").performClick()
        compose.onNodeWithTag("work_detail_list").performScrollToNode(hasTestTag("demo_accept"))
        compose.onNodeWithTag("demo_accept").performClick()
        compose.onNodeWithText("Результат принят. Заявка закрыта.").assertIsDisplayed()
    }

    @Test
    fun dispatcherCanFilterAndRouteAnAppeal() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Оператор АДС").performClick()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithTag("kind_appeal").performClick()
        compose.onNodeWithTag("work_list").performScrollToNode(hasTestTag("work_DEMO-220"))
        compose.onNodeWithTag("work_DEMO-220").assertIsDisplayed()
        compose.onNodeWithTag("work_DEMO-220").performClick()
        compose.onNodeWithTag("work_detail_list").performScrollToNode(hasTestTag("demo_route"))
        compose.onNodeWithTag("demo_route").performClick()
        compose.onNodeWithText("Обращение DEMO-220 передано в подразделение").assertIsDisplayed()
    }

    @Test
    fun managerCanRecordSyntheticInspectionAndDefect() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Начальник подразделения").performClick()
        compose.onNodeWithTag("nav_objects").performClick()
        compose.onNodeWithTag("objects_list").performScrollToNode(hasTestTag("demo_inspection_0"))
        compose.onNodeWithTag("demo_inspection_0").performClick()
        compose.onNodeWithTag("objects_list").performScrollToNode(hasText("Осмотров: 2 · дефектов: 0"))
        compose.onNodeWithText("Осмотров: 2 · дефектов: 0").assertIsDisplayed()
        compose.onNodeWithTag("objects_list").performScrollToNode(hasTestTag("demo_defect_0"))
        compose.onNodeWithTag("demo_defect_0").performClick()
        compose.onNodeWithTag("objects_list").performScrollToNode(hasText("Осмотров: 2 · дефектов: 1"))
        compose.onNodeWithText("Осмотров: 2 · дефектов: 1").assertIsDisplayed()
        // The other two houses stay untouched. Checked one by one: in a lazy list only the rows on screen exist, so
        // counting both at once depended on the screen height.
        for (index in listOf(1, 2)) {
            compose.onNodeWithTag("objects_list").performScrollToNode(hasTestTag("demo_house_stats_$index"))
            compose.onNodeWithTag("demo_house_stats_$index").assertTextEquals("Осмотров: 0 · дефектов: 0")
        }
        compose.onNodeWithTag("objects_list").performScrollToNode(hasText("ул. Садовая, 4, корпус 2, литера А"))
        compose.onNodeWithText("ул. Садовая, 4, корпус 2, литера А").assertIsDisplayed()
    }

    @Test
    fun offlineQueueBlocksSyncUntilConflictIsResolved() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithTag("nav_more").performClick()
        compose.onNodeWithTag("more_sync").performClick()
        compose.onNodeWithTag("demo_offline").performClick()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithTag("work_list").performScrollToNode(hasTestTag("work_DEMO-104"))
        compose.onNodeWithTag("work_DEMO-104").performClick()
        compose.onNodeWithTag("work_detail_list").performScrollToNode(hasTestTag("demo_start"))
        compose.onNodeWithTag("demo_start").performClick()
        compose.onNodeWithTag("nav_more").performClick()
        compose.onNodeWithTag("more_sync").performClick()
        compose.onNodeWithTag("demo_online").performClick()
        compose.onNodeWithTag("demo_conflict").performClick()
        compose.onNodeWithTag("demo_keep_draft").performScrollTo()
        compose.onNodeWithTag("demo_keep_draft").assertIsDisplayed()
        compose.onNodeWithTag("demo_sync_now").performScrollTo()
        compose.onNodeWithTag("demo_sync_now").assertIsNotEnabled()
        compose.onNodeWithTag("demo_keep_draft").performClick()
        compose.onNodeWithText("Черновик сохранён в учебном сценарии и доступен для повтора.").assertIsDisplayed()
        compose.onNodeWithTag("demo_sync_now").performScrollTo()
        compose.onNodeWithTag("demo_sync_now").performClick()
        compose.onNodeWithText("Учебная очередь обработана: 1 действий.").assertIsDisplayed()
    }

    @Test
    fun dashboardUsesRoleSpecificWorkAndTrueLatestRecord() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithText("Моя смена").assertIsDisplayed()
        compose.onNodeWithTag("home_list").performScrollToNode(hasText("Последнее обновление"))
        compose.onNodeWithText("Последнее обновление", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("home_list").performScrollToIndex(2)
        compose.onNodeWithTag("latest_work_card").assertIsDisplayed()
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Мастер ЖЭУ").performClick()
        compose.onNodeWithText("Работа участка").assertIsDisplayed()
        compose.onNodeWithText("Не назначено").assertIsDisplayed()
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Оператор АДС").performClick()
        compose.onNodeWithText("Сводка АДС").assertIsDisplayed()
        compose.onNodeWithText("На проверке").assertIsDisplayed()
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Начальник подразделения").performClick()
        compose.onNodeWithText("Контроль подразделения").assertIsDisplayed()
    }

    @Test
    fun queueShowsRecoverableErrorEmptyStateAndOfflineStatus() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithTag("nav_more").performClick()
        compose.onNodeWithTag("more_sync").performClick()
        compose.onNodeWithTag("demo_load_error").performClick()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithText("Не удалось обновить рабочую очередь", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("demo_retry_queue").performClick()
        compose.onNodeWithTag("nav_more").performClick()
        compose.onNodeWithTag("more_sync").performClick()
        compose.onNodeWithTag("demo_empty_queue").performClick()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithText("По этому фильтру работ нет", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("nav_more").performClick()
        compose.onNodeWithTag("more_sync").performClick()
        compose.onNodeWithTag("demo_offline").performClick()
        compose.onNodeWithText("Учебные данные").assertIsDisplayed()
    }

    @Test
    fun allFivePrimarySectionsAreReachable() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.onNodeWithText("Моя смена").assertIsDisplayed()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithText("Рабочая очередь").assertIsDisplayed()
        compose.onNodeWithTag("nav_objects").performClick()
        compose.onNodeWithText("Объекты и дома").assertIsDisplayed()
        compose.onNodeWithTag("nav_messages").performClick()
        compose.onNodeWithText("Рабочие сообщения").assertIsDisplayed()
        compose.onNodeWithTag("nav_more").performClick()
        compose.onNodeWithText("Сервисы сотрудника").assertIsDisplayed()
        compose.onNodeWithTag("nav_home").performClick()
        compose.onNodeWithText("Моя смена").assertIsDisplayed()
    }
}
