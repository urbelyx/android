package ru.urbelyx.app.tasks.ui

import ru.urbelyx.app.model.AppVersion
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import android.content.Intent
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import ru.urbelyx.app.design.ui.EmptyState
import ru.urbelyx.app.design.ui.PrimaryButton
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.StaffUiTheme
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.tasks.AppController
import ru.urbelyx.app.tasks.Stage

/**
 * Корень приложения. Рабочие экраны остаются под замком ПИН, смены пароля и ПИН —
 * поэтому после ввода ПИН открыт тот же раздел, отбор и карточка.
 */
@Composable
fun AppRoot(controller: AppController, version: String, dark: Boolean, notifications: Boolean = false) {
    StaffUiTheme(dark) {
        val session = controller.session
        val stage = controller.stage
        val working = session != null && stage !is Stage.SignedOut && stage !is Stage.Problem && stage !is Stage.Loading
        StatusBarIcons(darkIcons = !dark && stage != Stage.Main)
        Box(Modifier.fillMaxSize().navigationBarsPadding()) {
            if (working && session != null) MainShell(controller, session, version)
            if (notifications && stage == Stage.Main) AskNotificationsOnce()
            if (stage == Stage.Main) controller.loginRequest?.let { LoginRequestDialog(controller, it) }
            if (stage != Stage.Main) Cover(covered = working) { StageScreen(controller, stage) }
        }
    }
}

@Composable
private fun StageScreen(controller: AppController, stage: Stage) {
    val session = controller.session
    when (stage) {
        Stage.Loading -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.padding(top = 120.dp), color = staffPalette.accent)
        }
        is Stage.Problem -> Column(Modifier.fillMaxSize().padding(16.dp)) {
            EmptyState("Не удалось открыть", stage.message)
            PrimaryButton("Попробовать ещё раз", onClick = controller::retry, modifier = Modifier.padding(top = 12.dp))
            SecondaryButton("Выйти", onClick = controller::logout, modifier = Modifier.padding(top = 8.dp))
        }
        Stage.SignedOut -> LoginScreen(controller.busy, controller.error, controller::login, controller::loginByCode, controller::clearError)
        is Stage.ChangePassword -> ChangePasswordScreen(controller.busy, controller.error, stage.required,
            controller::changePassword, controller::cancelPasswordChange)
        // Отменить можно только смену уже заданного ПИН; первый ПИН обязателен.
        Stage.PinSetup -> PinSetupScreen(controller::setPin, onLater = if (controller.pinIsSet) controller::cancelPinChange else null)
        is Stage.Locked -> PinUnlockScreen(stage.wrongLeft, controller::unlock, controller::logout)
        is Stage.UpdateRequired -> UpdateScreen(stage.update)
        Stage.SecondFactorCode -> SecondFactorCodeScreen(controller)
        is Stage.DeviceWaiting -> DeviceWaitingScreen(controller, stage.text, stage.who)
        Stage.Main -> Unit
    }
}

/** Обязательное обновление: работать дальше нельзя, только скачать новую версию по ссылке ядра. */
@Composable
private fun UpdateScreen(update: AppVersion?) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        val name = update?.latestVersion?.let { "Установите версию $it." } ?: "Установите новую версию."
        EmptyState("Нужна новая версия приложения", listOfNotNull(name, update?.notes).joinToString("\n"))
        update?.downloadUrl?.let { url ->
            PrimaryButton("Скачать", onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            }, modifier = Modifier.padding(top = 12.dp).testTag("update_download"))
        }
    }
}

/** Непрозрачный слой поверх рабочих экранов: забирает нажатия и «Назад», чтобы под замком ничего не открылось. */
@Composable
private fun Cover(covered: Boolean, content: @Composable () -> Unit) {
    if (covered) BackHandler { }
    Box(
        Modifier.fillMaxSize().background(staffPalette.canvas)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
    ) { content() }
}

/** На светлых экранах входа значки строки состояния тёмные, на цветной шапке — светлые. */
@Composable
private fun StatusBarIcons(darkIcons: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = darkIcons
    }
}
