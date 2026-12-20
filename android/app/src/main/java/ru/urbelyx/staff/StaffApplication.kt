package ru.urbelyx.staff

import android.app.Application
import ru.urbelyx.staff.push.StaffPush
import ru.urbelyx.staff.push.StaffPushConfig

/** Запуск мгновенных уведомлений (FCM / RuStore) с ключами из сборки; без ключей ничего не запускается. */
class StaffApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        StaffPush.initialize(this, StaffPushConfig(
            firebaseAppId = BuildConfig.PUSH_FIREBASE_APP_ID,
            firebaseApiKey = BuildConfig.PUSH_FIREBASE_API_KEY,
            firebaseProjectId = BuildConfig.PUSH_FIREBASE_PROJECT_ID,
            firebaseSenderId = BuildConfig.PUSH_FIREBASE_SENDER_ID,
            ruStoreProjectId = BuildConfig.PUSH_RUSTORE_PROJECT_ID,
        ), BuildConfig.VERSION_NAME)
    }
}
