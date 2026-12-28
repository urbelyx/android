package ru.urbelyx.staff.work

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.brand.Brand
import ru.urbelyx.staff.design.ui.RoleDrawerSheet
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.model.Destination
import ru.urbelyx.staff.model.StaffSession
import ru.urbelyx.staff.network.StaffWorkerLoginCode
import java.io.File
import ru.urbelyx.staff.brand.R as BrandR

/**
 * Название, логотип и значок на экранах — из набора, с которым собирают (core:brand). Проходит с любым набором,
 * CI гоняет оба. Посмотреть: `./gradlew :feature:work:testDebugUnitTest --tests '*BrandScreensTest' -PstaffBrand=yadro`,
 * картинки в feature/work/build/outputs/brand. Это не эталоны: эталоны снимаются с набором по умолчанию.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h760dp-xxhdpi")
class BrandScreensTest {
    @get:Rule val compose = createComposeRule()

    private fun show(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            StaffUiTheme(dark = dark) { Box(Modifier.fillMaxSize().background(staffPalette.canvas)) { content() } }
        }
        compose.onRoot().captureRoboImage("build/outputs/brand/$name.png", roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
        noForeignName()
    }

    /** У другого набора на экране нет ни слова «Urbelyx»: ни в тексте, ни в подписи для озвучки. */
    private fun noForeignName() {
        if (Brand.NAME.contains("Urbelyx")) return
        val words = compose.onAllNodes(SemanticsMatcher("все элементы") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
        assertTrue(words.toString(), words.isNotEmpty() && words.none { it.contains("urbelyx", ignoreCase = true) })
    }

    @Composable private fun Login() = LoginScreen(loading = false, error = null, totpRequired = false, prototypeEnabled = false, onOpenPrototype = {}, onLogin = { _, _, _ -> })

    @Composable private fun Menu() = RoleDrawerSheet(StaffSession.worker("qa.worker", "Иванов Иван"), Destination.MY_TASKS, "Иванов Иван", "Исполнитель",
        onSelect = {}, version = "${Brand.NAME} 2.0.0")

    @Test fun login() = show("login") { Login() }
    @Test fun loginDark() = show("login_dark", dark = true) { Login() }
    @Test fun menu() = show("menu") { Menu() }
    @Test fun menuDark() = show("menu_dark", dark = true) { Menu() }

    @Test fun ownLogoGrowsToTheHeaderHeight() {
        assumeTrue(Brand.logo(dark = false) != null)
        show("login_size") { Login() }
        // Логотип 95 × 40 вытягивается по высоте шапки; без этого он остался бы мелким.
        compose.onNodeWithContentDescription(Brand.NAME).assertHeightIsEqualTo(52.dp).assertWidthIsAtLeast(120.dp)
    }

    @Test fun permissionExplanation() {
        show("notifications") { Box(Modifier.padding(16.dp)) { NotificationPermissionCard(onAllow = {}, onLater = {}) } }
        compose.onNodeWithText("${Brand.IN_TEXT} сразу сообщит о новой заявке", substring = true).assertExists()
    }

    @Test fun loginCodeForAWorker() {
        compose.setContent {
            StaffUiTheme(dark = false) {
                WorkerLoginCodeDialog("Иванов Иван", StaffWorkerLoginCode("04567890", "0456 7890", "2030-06-18T12:10:00+05:00"), busy = false, onNewCode = {}, onDismiss = {})
            }
        }
        compose.onNodeWithText("Исполнитель открывает ${Brand.IN_TEXT}").assertExists()
        noForeignName()
    }

    /** Значки набора рисуются на телефоне: знак виден на своём фоне, в шторке — на цветном кружке. */
    @Test fun icons() {
        val context = RuntimeEnvironment.getApplication()
        val launcher = context.getDrawable(BrandR.mipmap.ic_launcher)
        assertTrue(launcher is AdaptiveIconDrawable)
        val small = context.getDrawable(BrandR.drawable.ic_stat_brand)!!
        val picture = Bitmap.createBitmap(640, 320, Bitmap.Config.ARGB_8888)
        Canvas(picture).apply {
            launcher!!.setBounds(16, 16, 304, 304)
            launcher.draw(this)
            drawCircle(480f, 160f, 128f, android.graphics.Paint().apply { color = context.getColor(BrandR.color.staff_brand_notification) })
            small.setTint(android.graphics.Color.WHITE)
            small.setBounds(400, 80, 560, 240)
            small.draw(this)
        }
        File("build/outputs/brand").apply { mkdirs() }.resolve("icons.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        fun colours(left: Int) = (left until left + 160 step 8).flatMap { x -> (80 until 240 step 8).map { y -> picture.getPixel(x, y) } }.toSet().size
        assertNotEquals("на значке приложения ничего нет", 1, colours(80))
        assertNotEquals("в значке уведомления ничего нет", 1, colours(400))
    }
}
