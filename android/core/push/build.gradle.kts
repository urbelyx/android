plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Мгновенные уведомления (Core docs/staff-push.md): FCM для телефонов с Google-сервисами, RuStore Push — без них.
// Ключи проекта приходят из сборки (BuildConfig приложения), в репозитории их нет.
android {
    namespace = "ru.urbelyx.staff.push"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core:brand"))
    implementation(project(":core:network"))
    implementation(project(":core:offline"))
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-messaging")
    // RuStore Push SDK, актуальная версия по https://www.rustore.ru/help/sdk/push-notifications/kotlin-java (20.11.2026).
    implementation("ru.rustore.sdk:pushclient:7.6.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
