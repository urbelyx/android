package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.CoreIds
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.NewTaskOptions
import ru.urbelyx.staff.network.WorkTypeChoice
import ru.urbelyx.staff.network.WorkerAbsence
import ru.urbelyx.staff.offline.PendingStaffCommandEntity

/** Срок отсутствия в карточке человека и вид работ нераспознанной заявки. Все люди и адреса выдуманы. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h1240dp-xxhdpi")
class ScheduleAndClassifyTest {
    @get:Rule val compose = createComposeRule()
    private val clock = StaffLanguage.clock
    private val zone = TimeZone.getDefault()
    private val ural = ZoneId.of("Asia/Yekaterinburg")

    @Before fun fixedTime() { StaffLanguage.clock = { Instant.parse("2030-01-02T07:00:00Z") }; TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg")) }
    @After fun realTime() { StaffLanguage.clock = clock; TimeZone.setDefault(zone) }

    // 1–4 января включительно: конец у ядра — начало 5 января по Уралу.
    private val sick = WorkerAbsence("a1", "sick", "2029-12-31T19:00:00Z", "2030-01-04T19:00:00.000Z", "По звонку")
    private val leave = WorkerAbsence("a2", "vacation", "2030-02-10T00:00:00+05:00", "2030-02-24T00:00:00+05:00")

    @Test fun lastDayIsIncluded() {
        assertEquals(LocalDate.parse("2030-01-01") to LocalDate.parse("2030-01-04"), absenceDays(sick, ural))
        val now = StaffLanguage.clock()
        assertEquals("Больничный, сейчас", absenceTitle(sick, now)); assertEquals("Отпуск", absenceTitle(leave, now))
        assertEquals("Отсутствие, сейчас", absenceTitle(sick.copy(kind = ""), now))
        assertEquals("01.01 — 04.01", absencePeriod(sick, LocalDate.parse("2030-01-02"), ural))
        assertEquals("01.01.2030 — 04.01.2030", absencePeriod(sick, LocalDate.parse("2029-12-30"), ural))
    }

    @Test fun buttonSaysWhatWillHappen() {
        assertEquals(AbsenceMove("Продлить по 08.01", "2030-01-08"), absenceMove(sick, "08.01.2030", ural))
        assertEquals(AbsenceMove("Закончить раньше, 02.01", "2030-01-02"), absenceMove(sick, "02.01.2030", ural))
        assertNull(absenceMove(sick, "04.01.2030", ural).day)
        assertTrue(absenceMove(sick, "31.12.2029", ural).problem!!.contains("раньше начала"))
        assertNull(absenceMove(sick, "8 января", ural).day)
    }

    /** Без связи срок меняют дважды: второе изменение сверяется с первым, отказанное не считается, убранная отметка не видна. */
    @Test fun unsentChangesAreCounted() {
        fun command(action: String, body: String, error: String? = null) = PendingStaffCommandEntity(action + body, "p", "POST", "/workers/31/$action", body, "", 0, error)
        val moved = command("absenceend", """{"absenceId":"a1","to":"2030-01-08","expectedEndsAt":"x"}""")
        val shown = withUnsent(listOf(sick, leave), listOf(command("availability", "{}"), moved))!!
        assertEquals("2030-01-09T00:00:00+05:00", shown[0].endsAt); assertEquals(leave, shown[1])
        assertEquals(listOf(sick, leave), withUnsent(listOf(sick, leave), listOf(moved.copy(error = "Срок уже изменили"))))
        assertEquals(listOf(leave), withUnsent(listOf(sick, leave), listOf(moved, command("absenceremove", """{"absenceId":"a1"}"""))))
        assertNull(withUnsent(null, listOf(moved)))
    }

    /** Формы листаются сами, поэтому общей прокрутки вокруг нет. */
    @Composable private fun Screen(dark: Boolean, fontScale: Float, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalQuestionWindow provides { q -> Column { q.title(); q.text(); q.confirm(); q.dismiss() } }) {
            StaffUiTheme(dark = dark) {
                Column(Modifier.fillMaxWidth().background(staffPalette.canvas).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
            }
        }
    }
    private fun shot(name: String, dark: Boolean = false, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent { Screen(dark, fontScale, content) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/schedule/$name.png", roborazziOptions = screenshotOptions)
    }
    private fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private val absences: @Composable () -> Unit = {
        AbsenceList(listOf(sick, leave), enabled = true, { _, _ -> }, {})
        AbsenceEndForm(sick, "08.01.2030", null) {}
        AbsenceEndForm(sick, "31.12.2029", absenceMove(sick, "31.12.2029").problem) {}
    }
    @Test fun absence() = shot("absence", content = absences)
    @Test fun absenceDark() = shot("absence_dark", dark = true, content = absences)
    @Test fun absenceFont130() = shot("absence_font130", fontScale = 1.3f, content = absences)
    @Test fun absenceFont200() = shot("absence_font200", fontScale = 2f, content = absences)

    private val gas = WorkTypeChoice("t1", "Течь: стояк")
    private val light = WorkTypeChoice("t2", "Нет света в квартире", "s9", overHouse = true)
    private val options = NewTaskOptions(listOf(gas, light, WorkTypeChoice("t3", "Засор канализации")), listOf(HandoverService("s1", "ЖЭУ-1"), HandoverService("s2", "Аварийная")), everywhere = true)
    private val forms: @Composable () -> Unit = {
        ClassifyForm(options, false, gas, "", "ЖЭУ-1", null, {}, {}) {}
        ClassifyForm(options.copy(everywhere = false), false, light, "", "ЖЭУ-1", classifyStop(options.copy(everywhere = false), light, canAsk = true), {}, {}) {}
        ClassifyForm(options, false, null, "", "ЖЭУ-1", null, {}, {}) {}
    }
    @Test fun classify() = shot("classify", content = forms)
    @Test fun classifyDark() = shot("classify_dark", dark = true, content = forms)
    @Test fun classifyFont130() = shot("classify_font130", fontScale = 1.3f, content = forms)
    @Test fun classifyFont200() = shot("classify_font200", fontScale = 2f, content = forms)

    @Test fun removalAsksFirst() {
        val removed = mutableListOf<String>()
        compose.setContent { Screen(false, 1f) { AbsenceList(listOf(sick, leave), enabled = true, { _, _ -> }, { removed += it.id }) } }
        compose.onNodeWithTag("absence_remove_a2").performClick()
        assertTrue(removed.isEmpty())
        compose.onNodeWithTag("absence_remove_yes").performClick()
        assertEquals(listOf("a2"), removed)
    }

    @Test fun unknownAbsencesAreNamedUnknown() {
        compose.setContent { Screen(false, 1f) { AbsenceList(null, enabled = true, { _, _ -> }, {}) } }
        assertEquals(1, count("absences_unknown"))
    }

    private val service = "33333333-3333-4333-8333-333333339151"
    private fun task(needs: Boolean = true) = ForemanApplication(9151, "№9151", "new", "normal", "Обращение", "ул. Примерная, 1", "Что-то сломалось", "", "", "",
        CoreIds.number(service), "ЖЭУ-1", null, "", "none", needsWorkType = needs)
    private fun action(options: NewTaskOptions, sent: MutableList<Pair<String, String?>>) {
        compose.setContent { Screen(false, 1f) { ClassifyAction(task(), enabled = true, canAsk = false, load = { options }) { type, to -> sent += type.id to to } } }
        compose.onNodeWithTag("card_classify").performClick()
        compose.waitUntil(10_000) { compose.waitForIdle(); count("new_task_type_t1") == 1 }
    }

    /** Диспетчер службу не указал: её определит ядро. */
    @Test fun dispatcherLeavesTheServiceToTheCore() {
        val sent = mutableListOf<Pair<String, String?>>()
        action(options, sent)
        compose.onNodeWithTag("classify_send").assertIsNotEnabled()
        compose.onNodeWithTag("new_task_type_t1").performScrollTo().performClick()
        compose.onNodeWithTag("classify_send").performClick()
        assertEquals(listOf<Pair<String, String?>>("t1" to null), sent)
    }

    @Test fun dispatcherMayChooseTheService() {
        val sent = mutableListOf<Pair<String, String?>>()
        action(options, sent)
        compose.onNodeWithTag("new_task_type_t1").performScrollTo().performClick()
        compose.onNodeWithTag("classify_service_change").performScrollTo().performClick()
        compose.onNodeWithTag("handover_service_s2").performScrollTo().performClick()
        compose.onNodeWithTag("classify_send").performClick()
        assertEquals(listOf<Pair<String, String?>>("t1" to "s2"), sent)
    }

    /** Мастер оставляет заявку в своей службе, а чужую работу взять не может. */
    @Test fun masterKeepsTheTaskAndCannotTakeForeignWork() {
        val sent = mutableListOf<Pair<String, String?>>()
        action(options.copy(own = options.own.take(1), everywhere = false), sent)
        compose.onNodeWithTag("new_task_type_t2").performScrollTo().performClick()
        assertEquals(1, count("classify_stop"))
        compose.onNodeWithTag("classify_send").assertIsNotEnabled()
        compose.onNodeWithTag("new_task_type_change").performScrollTo().performClick()
        compose.onNodeWithTag("new_task_type_t1").performScrollTo().performClick()
        compose.onNodeWithTag("classify_send").performClick()
        assertEquals(listOf<Pair<String, String?>>("t1" to service), sent)
    }

    @Test fun withoutConnectionTheTaskIsAssignedAsBefore() = assertTrue(!canClassify(task(), null, offline = true) && !canClassify(task(needs = false), null, offline = false))
}
