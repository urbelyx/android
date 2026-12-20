package ru.urbelyx.staff.work.next

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import ru.urbelyx.staff.work.screenshotOptions
import org.junit.Rule
import ru.urbelyx.staff.design.ui.StaffUiTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Screenshots of the design mock-up for the next role screens. Synthetic data only. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class NextDesignScreensTest {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent { StaffUiTheme(dark) { content() } }
        compose.onRoot().captureRoboImage("src/test/screenshots/next/$name.png", roborazziOptions = screenshotOptions)
    }

    @Test fun workerHome() = shot("1_worker_home") { WorkerHomeMock() }
    @Test fun workerCard() = shot("2_worker_card") { WorkerCardMock() }
    @Test fun workerReport() = shot("3_worker_report") { WorkerReportSheetMock() }
    @Test fun workerOffline() = shot("4_worker_offline_queue") { OfflineQueueMock() }
    @Test fun supervisorQueue() = shot("5_master_queue") { SupervisorQueueMock() }
    @Test fun assignSheet() = shot("6_master_assign") { AssignSheetMock() }
    @Test fun review() = shot("7_review") { ReviewMock() }
    @Test fun workerHomeDark() = shot("8_worker_home_dark", dark = true) { WorkerHomeMock(offline = true) }
    @Test fun workerCardDark() = shot("9_worker_card_dark", dark = true) { WorkerCardMock() }
}
