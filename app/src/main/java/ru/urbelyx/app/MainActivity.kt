package ru.urbelyx.app

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ru.urbelyx.app.network.DeviceVault
import ru.urbelyx.app.network.PinLock
import ru.urbelyx.app.network.PreferencesPinStore
import ru.urbelyx.app.network.SessionVault
import ru.urbelyx.app.push.Push
import ru.urbelyx.app.push.PushOpen
import ru.urbelyx.app.tasks.AppController
import ru.urbelyx.app.tasks.ui.AppRoot

/** Одна активность: весь вход и экраны — в [AppRoot]. Логики работы здесь нет, она в ядре. */
class MainActivity : ComponentActivity() {
    private lateinit var controller: AppController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Экран не попадает в список недавних приложений и снимки: там могут быть адреса и телефоны.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val app = application as UrbelyxApp
        val push = app.pushConfig.configured
        val device = DeviceVault(this)
        app.api.device = device.deviceId to device.deviceName
        controller = AppController(app.api, SessionVault(this), PinLock(PreferencesPinStore(this)), lifecycleScope,
            BuildConfig.VERSION_CODE, device, deviceToken = if (push) ({ Push.deviceToken() }) else null)
        controller.start()
        openFrom(intent)
        lifecycleScope.launch { Push.loginRequests.collect { controller.checkLoginRequests() } }
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        setContent { AppRoot(controller, BuildConfig.VERSION_NAME, dark, notifications = push) }
    }

    /** Нажали на уведомление, когда приложение уже открыто. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    private fun openFrom(intent: Intent?) {
        when (PushOpen.takeKind(intent)) {
            "login_request" -> controller.checkLoginRequests()
            "device_pending" -> controller.openPeople()
        }
        PushOpen.take(intent)?.let(controller::openTask)
    }

    override fun onStop() {
        super.onStop()
        controller.onBackground()
    }

    override fun onStart() {
        super.onStart()
        if (::controller.isInitialized) controller.onForeground()
    }
}
