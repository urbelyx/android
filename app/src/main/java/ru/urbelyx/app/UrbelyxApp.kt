package ru.urbelyx.app

import android.app.Application
import ru.urbelyx.app.network.PlatformApi
import ru.urbelyx.app.push.Push
import ru.urbelyx.app.push.PushConfig

/** Общий доступ к ядру и запуск уведомлений (ключи Firebase — из сборки, в репозитории их нет). */
class UrbelyxApp : Application() {
    val api: PlatformApi by lazy { PlatformApi(BuildConfig.SERVER_URL, BuildConfig.VERSION_NAME, appBuild = BuildConfig.VERSION_CODE) }
    val pushConfig = PushConfig(
        appId = BuildConfig.PUSH_FIREBASE_APP_ID, apiKey = BuildConfig.PUSH_FIREBASE_API_KEY,
        projectId = BuildConfig.PUSH_FIREBASE_PROJECT_ID, senderId = BuildConfig.PUSH_FIREBASE_SENDER_ID,
    )

    override fun onCreate() {
        super.onCreate()
        Push.initialize(this, pushConfig, api)
    }
}
