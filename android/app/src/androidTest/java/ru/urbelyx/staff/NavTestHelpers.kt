package ru.urbelyx.staff

import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick

/** Разделы теперь в боковом меню: открыть его кнопкой в шапке (nav_menu) и нажать пункт с тегом [tag]. */
fun ComposeTestRule.openNav(tag: String) {
    waitUntil(30_000) { onAllNodesWithTag("nav_menu").fetchSemanticsNodes().isNotEmpty() }
    onNodeWithTag("nav_menu").performClick()
    waitUntil(10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    onNodeWithTag(tag).performClick()
    waitForIdle()
}
