plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("io.github.takahirom.roborazzi")
}

android {
    namespace = "ru.urbelyx.staff.work"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // JVM screenshot tests (Roborazzi + Robolectric) render real screens with synthetic data.
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":core:brand"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:offline"))
    implementation(project(":core:design"))
    implementation(project(":core:push"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    // QR-код входа исполнителя: системный сканер Google Play services, без разрешения на камеру.
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // QR-код входа на экране мастера рисуется на телефоне из 8 цифр (ZXing core, без сети и сервисов Google).
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    // Те же иконки, что в core:design (уже в APK): QR, сканер, обновление кода.
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.43.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.43.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-junit-rule:1.43.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Robolectric скачивает образ Android при тестах. Maven Central отвечает 429 на этот большой файл с машин CI,
// поэтому берём его с зеркала Maven Central от Google (тот же файл, тот же путь).
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
}

// ВРЕМЕННО, для поиска причины: порядок проверок и полный текст отказа. Убрать до слияния.
tasks.withType<Test>().configureEach {
    failFast = true
    // При первом отказе печатаем потоки машины проверок: кто занят.
    doFirst { Thread { Thread.sleep(150_000); runCatching { ProcessBuilder("sh", "-c", "for p in $(jps -l | grep -i GradleWorkerMain | cut -d' ' -f1); do echo DUMP \$p; jstack \$p | grep -A60 'Test worker\\|Main Thread\\|SDK '; top -b -n1 | head -15; free -m; done").inheritIO().start() } }.apply { isDaemon = true }.start() }
    testLogging { events("started", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
