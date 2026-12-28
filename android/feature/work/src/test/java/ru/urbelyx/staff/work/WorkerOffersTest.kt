package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.NetworkChip
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.TopBar
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.OfferDeclineReason
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.network.WorkerOffer
import java.time.Instant
import java.util.TimeZone

/** Предложенные заявки у исполнителя: карточка, ответы, причина отказа. Снимки: светлая, тёмная тема, шрифт 1,3 и 2,0. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class WorkerOffersTest {
    @get:Rule val compose = createComposeRule()
    private var savedZone: TimeZone? = null

    @Before fun fixTime() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg"))
        StaffLanguage.clock = { Instant.parse("2026-12-23T04:00:00Z") }
    }

    @After fun restoreTime() {
        StaffLanguage.clock = { Instant.now() }
        savedZone?.let(TimeZone::setDefault)
    }

    private val leak = WorkerOffer("o-41", "t-41", 1401, "Течь: протекает стояк", "ул. Учебная, 5", "2026-12-23T18:00:00+05:00", work = "Сантехник · сложность: обычная")
    private val drain = WorkerOffer("o-42", "t-42", 1402, "Засор канализации", "", "2026-12-25T12:00:00+05:00", work = "Сантехник · сложность: сложная")
    private val free = WorkerOffer("", "t-43", 1403, "Не работает освещение в подъезде", "ул. Учебная, 7", "2026-12-24T12:00:00+05:00",
        work = "Электрик · сложность: простая", urgent = true, version = 3)
    private val mine = WorkerApplication(id = 1390, publicNumber = "№1390", topic = "Замена крана", priority = "normal", status = "in_progress", address = "ул. Учебная, 9, кв. 4",
        description = "", dueAt = "2026-12-24T12:00:00+05:00", departmentName = "ЖЭУ №1", departmentPhone = "", completionReportState = "", completionResult = "", createdAt = "", updatedAt = "")

    private fun show(dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            StaffUiTheme(dark = dark) { Box(Modifier.fillMaxSize().background(staffPalette.canvas)) { content() } }
        }
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("src/test/screenshots/offers/$name.png", roborazziOptions = screenshotOptions)

    @Composable private fun Home(busy: String? = null, onAccept: (WorkerOffer) -> Unit = {}, onDecline: (WorkerOffer) -> Unit = {}) = Column(Modifier.fillMaxSize()) {
        TopBar("Мои заявки", "Иванов И. · ЖЭУ №1", onMenu = {}) { NetworkChip(offline = false, pending = 0) }
        WorkerTasksScreen(tasks = listOf(mine), staleTasks = emptyList(), unsentApplicationIds = emptySet(), busy = false, error = null, onSelect = {},
            offers = listOf(leak, drain), offerBusy = busy, onAcceptOffer = onAccept, onDeclineOffer = onDecline)
    }

    @Composable private fun Free(tasks: List<WorkerApplication> = listOf(mine), onAccept: (WorkerOffer) -> Unit = {}) =
        WorkerTasksScreen(tasks = tasks, staleTasks = emptyList(), unsentApplicationIds = emptySet(), busy = false, error = null, onSelect = {},
            offers = listOf(free), onAcceptOffer = onAccept)

    @Test fun freeLight() { show { Free() }; shot("free") }
    @Test fun freeDark() { show(dark = true) { Free() }; shot("free_dark") }
    @Test fun freeHugeFont() { show(fontScale = 2f) { Free(tasks = emptyList()) }; shot("free_font200") }

    // Карточка отдельно: на полном экране при таком шрифте кнопки уходят за нижний край снимка.
    @Test fun cardHugeFont() { show(fontScale = 2f) { Box(Modifier.padding(16.dp)) { OfferCard(leak, enabled = true, onAccept = {}, onDecline = {}) } }; shot("card_font200") }

    @Test fun aFreeRequestHasOneAnswerAndIsNotCalledAnOffer() {
        val taken = mutableListOf<Int?>()
        show { Free(onAccept = { taken += it.version }) }
        compose.onNodeWithTag("offer_accept_1403").performScrollTo().performClick()
        assertEquals(listOf<Int?>(3), taken)
        compose.onNodeWithTag("offer_decline_1403").assertDoesNotExist()
        compose.onNodeWithText("Вам предложены").assertDoesNotExist()
        compose.onNodeWithTag("worker_filter_urgent").performClick()
        compose.onNodeWithTag("offer_accept_1403").assertDoesNotExist()
    }

    @Test fun homeLight() { show { Home() }; shot("home") }
    @Test fun homeDark() { show(dark = true) { Home() }; shot("home_dark") }
    @Test fun homeLargeFont() { show(fontScale = 1.3f) { Home() }; shot("home_font130") }
    @Test fun homeHugeFont() { show(fontScale = 2f) { Home() }; shot("home_font200") }

    @Composable private fun Reasons(onPick: (OfferDeclineReason) -> Unit = {}, onBack: () -> Unit = {}) =
        Box(Modifier.padding(16.dp)) { OfferDeclineCard(leak, onPick, onBack) }

    @Test fun reasonsLight() { show { Reasons() }; shot("reasons") }
    @Test fun reasonsDark() { show(dark = true) { Reasons() }; shot("reasons_dark") }
    @Test fun reasonsHugeFont() { show(fontScale = 2f) { Reasons() }; shot("reasons_font200") }

    @Test fun eachButtonAnswersItsOwnOffer() {
        val answers = mutableListOf<String>()
        show { Home(onAccept = { answers += "accept ${it.number}" }, onDecline = { answers += "decline ${it.number}" }) }
        compose.onNodeWithTag("offer_accept_1401").performClick()
        compose.onNodeWithTag("offer_decline_1401").performClick()
        assertEquals(listOf("accept 1401", "decline 1401"), answers)
        compose.onNodeWithText("Вам предложены").assertExists()
    }

    @Test fun whileAnAnswerIsSentNothingCanBePressedTwice() {
        show { Home(busy = "o-41") }
        compose.onNodeWithTag("offer_accept_1401").assertIsNotEnabled()
        compose.onNodeWithTag("offer_decline_1401").assertIsNotEnabled()
    }

    @Test fun oneTapGivesTheReasonAndBackSendsNothing() {
        val picked = mutableListOf<OfferDeclineReason>()
        var back = 0
        show { Reasons(onPick = { picked += it }, onBack = { back++ }) }
        OfferDeclineReason.entries.forEach { compose.onNodeWithTag("offer_reason_${it.code}").performScrollTo().performClick() }
        compose.onNodeWithTag("offer_reason_back").performScrollTo().performClick()
        assertEquals(OfferDeclineReason.entries.toList(), picked)
        assertEquals(1, back)
    }
}
