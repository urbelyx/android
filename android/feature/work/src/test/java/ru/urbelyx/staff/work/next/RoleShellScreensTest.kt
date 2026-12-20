package ru.urbelyx.staff.work.next

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.takahirom.roborazzi.captureRoboImage
import ru.urbelyx.staff.work.screenshotOptions
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.ui.RoleBottomBar
import ru.urbelyx.staff.design.ui.label
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.model.Destination
import ru.urbelyx.staff.model.FeatureRegistry
import ru.urbelyx.staff.model.StaffSession

/** One look, a different bottom bar and card actions per role — decided by capabilities only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class RoleShellScreensTest {
    @get:Rule val compose = createComposeRule()

    private val roles = listOf(
        "Исполнитель" to StaffSession.worker("qa.worker", "QA"),
        "Руководитель ЖЭУ (мастер)" to StaffSession.staff("qa.head", "QA", listOf("queue.read", "application.read", "application.update", "application.completion_review")),
        "Оператор АДС" to StaffSession.staff("qa.ads", "QA", listOf("queue.read", "application.read")),
        "Без прав" to StaffSession.staff("qa.none", "QA", emptyList()),
    )

    @Test fun bottomBarPerRole() {
        compose.setContent {
            StaffUiTheme {
                Column(Modifier.fillMaxWidth().background(staffPalette.canvas)) {
                    roles.forEach { (title, session) ->
                        val actions = FeatureRegistry.Default.cardActions(session).sortedBy { it.ordinal }.joinToString { it.label() }.ifEmpty { "только просмотр" }
                        Text(title, Modifier.padding(start = 16.dp, top = 18.dp), color = staffPalette.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("Кнопки в карточке: $actions", Modifier.padding(start = 16.dp, bottom = 6.dp), color = staffPalette.muted, fontSize = 12.sp)
                        RoleBottomBar(session, selected = FeatureRegistry.Default.bottomBar(session).first(), badges = mapOf(Destination.REVIEW to 3))
                    }
                }
            }
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/next/0_role_bottom_bars.png", roborazziOptions = screenshotOptions)
    }
}
