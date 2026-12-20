package ru.urbelyx.staff

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StaffAppNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<DebugDemoActivity>()

    @Test
    fun debugLoginOpensSyntheticAppShellAndRoleFlows() {
        compose.onNodeWithText("Учебные данные").assertIsDisplayed()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithTag("work_list").performScrollToNode(hasTestTag("work_DEMO-104"))
        compose.onNodeWithTag("work_DEMO-104").assertIsDisplayed()
        compose.onNodeWithTag("role_picker").performClick()
        compose.onNodeWithText("Оператор АДС").performClick()
        compose.onNodeWithTag("nav_work").performClick()
        compose.onNodeWithTag("work_list").performScrollToNode(hasTestTag("work_DEMO-203"))
        compose.onNodeWithTag("work_DEMO-203").performClick()
        compose.onNodeWithTag("work_detail_list").performScrollToNode(hasTestTag("demo_accept"))
        compose.onNodeWithTag("demo_accept").assertIsDisplayed()
    }
}
