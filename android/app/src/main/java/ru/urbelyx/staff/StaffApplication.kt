package ru.urbelyx.staff

import android.app.Application
import ru.urbelyx.staff.push.StaffPush
import ru.urbelyx.staff.push.StaffPushConfig

/** Запуск мгновенных уведомлений (FCM / RuStore) с ключами из сборки; без ключей ничего не запускается. */
class StaffApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Номер сборки уходит в каждом запросе: ядро по нему требует обновиться (426). Ставим здесь, а не на экране:
        // фоновая отправка и проверка новых заявок идут и тогда, когда приложение никто не открывал.
        ru.urbelyx.staff.network.CoreClient.appBuild = BuildConfig.VERSION_CODE
        StaffPush.initialize(this, StaffPushConfig(
            firebaseAppId = BuildConfig.PUSH_FIREBASE_APP_ID,
            firebaseApiKey = BuildConfig.PUSH_FIREBASE_API_KEY,
            firebaseProjectId = BuildConfig.PUSH_FIREBASE_PROJECT_ID,
            firebaseSenderId = BuildConfig.PUSH_FIREBASE_SENDER_ID,
            ruStoreProjectId = BuildConfig.PUSH_RUSTORE_PROJECT_ID,
        ), BuildConfig.VERSION_NAME)
    }
}
