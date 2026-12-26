package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.ui.NetworkChip
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.TopBar
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.NewTaskOptions
import ru.urbelyx.staff.network.WorkTypeChoice
import java.io.IOException

/** Снимки «Новой заявки» и причин отмены: выдуманные данные, светлая и тёмная тема, шрифт 1,3 и 2,0. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class NewTaskShotsTest {
    @get:Rule val compose = createComposeRule()

    private val types = listOf("Засор канализации", "Замена крана", "Нет отопления", "Нет света в подъезде", "Протечка кровли", "Течь трубы", "Уборка подъезда", "Электрощит", "Домофон")
        .mapIndexed { i, title -> WorkTypeChoice("w$i", title) }
    private val options = NewTaskOptions(types, listOf(HandoverService("s1", "ЖЭУ-1")), everywhere = true)

    private fun shot(name: String, dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                StaffUiTheme(dark = dark) { Column(Modifier.fillMaxSize().background(staffPalette.canvas)) { content() } }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/newtask/$name.png", roborazziOptions = screenshotOptions)
    }

    private fun state(change: NewTaskDraft.() -> NewTaskDraft = { this }) = NewTaskState().apply { openFor("1"); runBlocking { loadOptions { this@NewTaskShotsTest.options } }; edit(change) }
    private val filled: NewTaskDraft.() -> NewTaskDraft = { copy(address = "ул. Учебная, 15", house = HouseChoice("h", "ул. Учебная, 15"), premise = "12", phone = "+7 999 000-00-00",
        text = "Капает труба под раковиной, соседи снизу жалуются", workType = types[5]) }

    @Composable private fun Form(state: NewTaskState) {
        TopBar("Новая заявка", null, onBack = {}) { NetworkChip(offline = false, pending = 0) }
        NewTaskScreen(state, { options }, { emptyList() }) {}
    }

    @Test fun empty() = shot("empty") { Form(state()) }

    @Test fun form() = shot("form") { Form(state(filled)) }
    @Test fun formDark() = shot("form_dark", dark = true) { Form(state(filled)) }
    @Test fun formFont130() = shot("form_font130", fontScale = 1.3f) { Form(state(filled)) }
    @Test fun formFont200() = shot("form_font200", fontScale = 2f) { Form(state(filled)) }

    private fun unanswered() = state(filled).apply { runBlocking { send({ _, _ -> throw IOException() }, {}) } }
    @Test fun noAnswer() = shot("no_answer") { Form(unanswered()) }
    @Test fun noAnswerDark() = shot("no_answer_dark", dark = true) { Form(unanswered()) }
    @Test fun noAnswerFont130() = shot("no_answer_font130", fontScale = 1.3f) { Form(unanswered()) }
    @Test fun noAnswerFont200() = shot("no_answer_font200", fontScale = 2f) { Form(unanswered()) }

    @Composable private fun Reasons() = Column(Modifier.padding(24.dp)) { CancelForm(CANCEL_REASONS.first()) {} }
    @Test fun cancel() = shot("cancel") { Reasons() }
    @Test fun cancelDark() = shot("cancel_dark", dark = true) { Reasons() }
    @Test fun cancelFont130() = shot("cancel_font130", fontScale = 1.3f) { Reasons() }
    @Test fun cancelFont200() = shot("cancel_font200", fontScale = 2f) { Reasons() }
}
