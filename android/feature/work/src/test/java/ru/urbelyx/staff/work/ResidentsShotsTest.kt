package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.staffPalette
import java.io.IOException

/** «Жители» и карточки: нажатия и снимки. Данные выдуманы. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class ResidentsShotsTest {
    @get:Rule val compose = createComposeRule()
    private val source = FakeResidents()
    private val panel = PanelState().apply { open("1", "accounts") }
    private val tasks = mutableListOf<Long>()

    /** Проверка идёт на главном потоке: ответ «сервера» дойдёт до экрана, только если между проверками этот поток освобождать. */
    private fun until(done: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); done() }

    private fun show(dark: Boolean = false, fontScale: Float = 1f, modules: List<ru.urbelyx.staff.network.StaffModule> = residentsModules) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            StaffUiTheme(dark = dark) {
                Column(Modifier.fillMaxSize().background(staffPalette.canvas)) {
                    PanelTopBar(panel, modules, "Иван Примеров", HeaderNetwork(false, false, 0, 0), {}, {})
                    PanelScreen(panel, modules, source, FakeOutages(), FakeJournal(), FakeStandIns(), FakeAway(), null, { tasks += it }, { throw AssertionError(it) })
                }
            }
        }
    }

    private fun ready(tag: String) { compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }; compose.waitForIdle() }

    private fun shot(name: String, ready: String, dark: Boolean = false, fontScale: Float = 1f) {
        show(dark, fontScale); ready(ready)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("panel_loading").fetchSemanticsNodes().isEmpty() }
        compose.onRoot().captureRoboImage("src/test/screenshots/residents/$name.png", roborazziOptions = screenshotOptions)
    }

    private fun looks(name: String, ready: String, set: () -> Unit, dark: Boolean = false, fontScale: Float = 1f) { set(); shot(name, ready, dark, fontScale) }

    private val openList = { panel.residents.query = "учебная 15" }
    @Test fun list() = looks("list", "resident_a1", openList)
    @Test fun listDark() = looks("list_dark", "resident_a1", openList, dark = true)
    @Test fun listFont130() = looks("list_font130", "resident_a1", openList, fontScale = 1.3f)
    @Test fun listFont200() = looks("list_font200", "resident_a1", openList, fontScale = 2f)

    private val openAccount = { panel.show(PanelCard(PanelPage.ACCOUNT, "a1")) }
    @Test fun account() = looks("account", "account_phone", openAccount)
    @Test fun accountDark() = looks("account_dark", "account_phone", openAccount, dark = true)
    @Test fun accountFont130() = looks("account_font130", "account_phone", openAccount, fontScale = 1.3f)
    @Test fun accountFont200() = looks("account_font200", "account_phone", openAccount, fontScale = 2f)

    private val openHouse = { panel.show(PanelCard(PanelPage.HOUSE, "h1")) }
    @Test fun house() = looks("house", "place_task_t1", openHouse)
    @Test fun houseDark() = looks("house_dark", "place_task_t1", openHouse, dark = true)
    @Test fun houseFont130() = looks("house_font130", "place_task_t1", openHouse, fontScale = 1.3f)
    @Test fun houseFont200() = looks("house_font200", "place_task_t1", openHouse, fontScale = 2f)

    private val openLinks = { panel.residents.tab = ResidentsTab.LINKS }
    @Test fun links() = looks("links", "link_l1", openLinks)
    @Test fun linksDark() = looks("links_dark", "link_l1", openLinks, dark = true)
    @Test fun linksFont130() = looks("links_font130", "link_l1", openLinks, fontScale = 1.3f)
    @Test fun linksFont200() = looks("links_font200", "link_l1", openLinks, fontScale = 2f)

    @Test fun emptySearchSaysWhatToType() { show(); compose.onNodeWithText("Найдите лицевой счёт").assertIsDisplayed(); assertTrue(source.asked.isEmpty()) }

    @Test fun offlineSaysSoAndRetries() {
        openList(); source.fail = IOException(); show(); ready("panel_failed")
        source.fail = null
        compose.onNodeWithTag("panel_retry").performClick(); ready("resident_a1")
    }

    @Test fun linksOnlyForThoseWhoConfirm() {
        openLinks(); show(modules = residentsModules.map { it.copy(capabilities = setOf("accounts.read")) })
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag("residents_tab_LINKS").fetchSemanticsNodes().size)
        assertTrue(source.asked.none { it.startsWith("links") })
    }

    @Test fun fromAccountToHouseAndTask() {
        openAccount(); show(); ready("account_phone")
        compose.onNodeWithTag("account_house").performScrollTo().performClick(); ready("place_task_t1")
        assertEquals(PanelPage.HOUSE, panel.card?.page)
        compose.onNodeWithTag("place_task_t1").performScrollTo().performClick()
        assertEquals(listOf(41L), tasks)
    }

    @Test fun refusalAsksFirst() {
        openLinks(); show(); ready("link_l1")
        compose.onNodeWithTag("residents_list").performScrollToNode(hasTestTag("link_l1"))
        compose.onNodeWithTag("link_reject_l1").performClick()
        assertFalse("reject l1" in source.asked)
        compose.onNodeWithTag("link_yes").performClick()
        until { "reject l1" in source.asked && panel.residents.deciding == null }
    }
}
