plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Уведомления на телефон (модуль push ядра): только FCM, только data-сообщения. Ключи проекта Firebase приходят
// из сборки приложения (BuildConfig), в репозитории их нет. Без ключей модуль ничего не запускает.
android {
    namespace = "ru.urbelyx.app.push"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core:network"))
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
