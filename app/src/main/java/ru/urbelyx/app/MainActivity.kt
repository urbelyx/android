package ru.urbelyx.app

import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import ru.urbelyx.app.network.PinLock
import ru.urbelyx.app.network.PlatformApi
import ru.urbelyx.app.network.PreferencesPinStore
import ru.urbelyx.app.network.SessionVault
import ru.urbelyx.app.tasks.AppController
import ru.urbelyx.app.tasks.ui.AppRoot

/** Одна активность: весь вход и экраны — в [AppRoot]. Логики работы здесь нет, она в ядре. */
class MainActivity : ComponentActivity() {
    private lateinit var controller: AppController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Экран не попадает в список недавних приложений и снимки: там могут быть адреса и телефоны.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val api = PlatformApi(BuildConfig.SERVER_URL, BuildConfig.VERSION_NAME, appBuild = BuildConfig.VERSION_CODE)
        controller = AppController(api, SessionVault(this), PinLock(PreferencesPinStore(this)), lifecycleScope, BuildConfig.VERSION_CODE)
        controller.start()
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        setContent { AppRoot(controller, BuildConfig.VERSION_NAME, dark) }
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
