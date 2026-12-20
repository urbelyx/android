package ru.urbelyx.app.tasks.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.urbelyx.app.design.ui.EmptyState
import ru.urbelyx.app.design.ui.FadeIn
import ru.urbelyx.app.design.ui.PrimaryButton
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.StaffUiTheme
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.tasks.AppController
import ru.urbelyx.app.tasks.Stage

/** Корень приложения: экран по этапу входа. */
@Composable
fun AppRoot(controller: AppController, version: String, dark: Boolean) {
    StaffUiTheme(dark) { Box(Modifier.fillMaxSize().navigationBarsPadding()) {
        val session = controller.session
        when (val stage = controller.stage) {
            Stage.Loading -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.padding(top = 120.dp), color = staffPalette.accent)
            }
            is Stage.Problem -> Column(Modifier.fillMaxSize().padding(16.dp)) {
                EmptyState("Не удалось открыть", stage.message)
                PrimaryButton("Попробовать ещё раз", onClick = controller::retry, modifier = Modifier.padding(top = 12.dp))
                SecondaryButton("Выйти", onClick = controller::logout, modifier = Modifier.padding(top = 8.dp))
            }
            Stage.SignedOut -> LoginScreen(controller.busy, controller.error, controller::login)
            is Stage.ChangePassword -> ChangePasswordScreen(controller.busy, controller.error, stage.required,
                controller::changePassword, controller::cancelPasswordChange)
            Stage.PinSetup -> PinSetupScreen(controller::setPin, onLater = if (session != null) controller::cancelPinChange else null)
            is Stage.Locked -> PinUnlockScreen(session?.me?.name, stage.wrongLeft, controller::unlock, controller::logout)
            Stage.Main -> if (session != null) FadeIn { MainShell(controller, session, version) }
        }
    } }
}
