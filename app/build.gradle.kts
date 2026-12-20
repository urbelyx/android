plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ru.urbelyx.app"
    compileSdk = 35

    defaultConfig {
        // Тот же номер приложения, что у старого: под него зарегистрирован проект уведомлений (Firebase).
        applicationId = "ru.urbelyx.staff"
        minSdk = 26
        targetSdk = 35
        versionCode = providers.gradleProperty("appVersionCode").map { it.toInt() }.getOrElse(1)
        versionName = providers.gradleProperty("appVersionName").getOrElse("2.0.0-dev")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Адрес сервера в открытый репозиторий не кладём. Берётся при сборке:
    // -PserverUrl=https://... или файл ~/.urbelyx-staff/server-url (рядом с ключом подписи).
    // В отладочной сборке по умолчанию — ядро на компьютере разработчика (эмулятор видит его как 10.0.2.2).
    val serverUrl = providers.gradleProperty("serverUrl").orNull
        ?: File(System.getProperty("user.home"), ".urbelyx-staff/server-url").takeIf { it.isFile }?.readText()?.trim()
    fun urlField(url: String, httpsOnly: Boolean): String {
        val clean = url.trim().trimEnd('/')
        require(clean.startsWith("https://") || (!httpsOnly && clean.startsWith("http://"))) { "serverUrl: нужен https://" }
        require(Regex("^[A-Za-z0-9:/._-]+$").matches(clean)) { "serverUrl: недопустимый знак" }
        return "\"$clean\""
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("ANDROID_RELEASE_KEYSTORE_PATH").orEmpty()
            if (keystorePath.isNotBlank()) {
                require(!File(keystorePath).canonicalPath.startsWith(rootProject.projectDir.canonicalPath + File.separator)) { "Ключ подписи — только вне репозитория" }
                storeFile = File(keystorePath)
            }
            storePassword = System.getenv("ANDROID_RELEASE_STORE_PASSWORD").orEmpty()
            keyAlias = System.getenv("ANDROID_RELEASE_KEY_ALIAS").orEmpty()
            keyPassword = System.getenv("ANDROID_RELEASE_KEY_PASSWORD").orEmpty()
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".dev"
            buildConfigField("String", "SERVER_URL", urlField(serverUrl ?: "http://10.0.2.2:3100", httpsOnly = false))
        }
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
            // Выпуск — только https: иначе в сборку попадёт заглушка и приложение честно не соединится.
            val releaseUrl = serverUrl?.takeIf { it.trim().startsWith("https://") } ?: "https://server-url-not-set.invalid"
            buildConfigField("String", "SERVER_URL", urlField(releaseUrl, httpsOnly = true))
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core:network"))
    implementation(project(":core:design"))
    implementation(project(":feature:tasks"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")

    // Живая проверка входа на эмуляторе (LiveSignInTest), учётка — параметрами запуска.
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation(project(":core:network"))
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
