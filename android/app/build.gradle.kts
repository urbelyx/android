plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Коммит, из которого собрана сборка: лежит в APK (assets/build-commit.txt), его сверяет scripts/emulator-install.sh.
val buildCommit = providers.exec {
    commandLine("git", "rev-parse", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim() }
val writeBuildCommit = tasks.register("writeBuildCommit") {
    val out = layout.buildDirectory.dir("generated/build-commit")
    val commit = buildCommit
    outputs.dir(out)
    outputs.upToDateWhen { false }
    doLast {
        val file = out.get().file("build-commit.txt").asFile
        file.parentFile.mkdirs()
        file.writeText(commit.getOrElse("").ifBlank { "unknown" })
    }
}

android {
    namespace = "ru.urbelyx.staff"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.urbelyx.staff"
        minSdk = 26
        targetSdk = 35
        versionCode = providers.gradleProperty("staffVersionCode").map { it.toInt() }.getOrElse(1)
        versionName = providers.gradleProperty("staffVersionName").getOrElse("0.1.0")
        testInstrumentationRunner = "ru.urbelyx.staff.StaffTestRunner"
    }

    signingConfigs {
        create("staffRelease") {
            val keystorePath = System.getenv("ANDROID_RELEASE_KEYSTORE_PATH").orEmpty()
            val projectPath = rootProject.projectDir.canonicalPath + File.separator
            if (keystorePath.isNotBlank()) {
                require(!File(keystorePath).canonicalPath.startsWith(projectPath)) { "Release keystore must stay outside the repository" }
                storeFile = File(keystorePath)
            }
            storePassword = System.getenv("ANDROID_RELEASE_STORE_PASSWORD").orEmpty()
            keyAlias = System.getenv("ANDROID_RELEASE_KEY_ALIAS").orEmpty()
            keyPassword = System.getenv("ANDROID_RELEASE_KEY_PASSWORD").orEmpty()
        }
    }

    // Employees never type a server address: it is built into the app.
    // Ядро новой платформы (сейчас тестовый сервер). Порт 8443 обязателен.
    // Either can be overridden at build time with -PstaffServerUrl=https://...
    val staffServerUrlOverride = providers.gradleProperty("staffServerUrl").orNull
    fun serverUrlField(default: String): String {
        val url = (staffServerUrlOverride ?: default).trim().trimEnd('/')
        require(url.startsWith("https://")) { "staffServerUrl must start with https://" }
        return "\"$url\""
    }
    // Мгновенные уведомления (Core docs/staff-push.md). google-services.json лежит ВНЕ репозитория:
    // по умолчанию ~/.urbelyx-staff/google-services.json (рядом с ключом подписи), путь можно задать -PstaffGoogleServicesJson=...
    // ID проекта RuStore Push — -PstaffRuStoreProjectId=... или файл ~/.urbelyx-staff/rustore-push-project-id.
    // Нет файла — этот поставщик в сборке выключен, приложение работает на опросе раз в 15 минут, как раньше.
    val staffHome = File(System.getProperty("user.home"), ".urbelyx-staff")
    val googleServicesFile = providers.gradleProperty("staffGoogleServicesJson").map { File(it) }.getOrElse(File(staffHome, "google-services.json"))
    val firebase: Map<String, String> = if (googleServicesFile.isFile) {
        require(!googleServicesFile.canonicalPath.startsWith(rootProject.projectDir.canonicalPath + File.separator)) { "google-services.json must stay outside the repository" }
        @Suppress("UNCHECKED_CAST")
        val json = groovy.json.JsonSlurper().parse(googleServicesFile) as Map<String, Any?>
        val project = json["project_info"] as Map<String, Any?>
        val client = (json["client"] as List<Map<String, Any?>>).first { entry ->
            ((entry["client_info"] as Map<String, Any?>)["android_client_info"] as Map<String, Any?>)["package_name"] == "ru.urbelyx.staff"
        }
        mapOf(
            "appId" to (client["client_info"] as Map<String, Any?>)["mobilesdk_app_id"].toString(),
            "apiKey" to ((client["api_key"] as List<Map<String, Any?>>).first()["current_key"]).toString(),
            "projectId" to project["project_id"].toString(),
            "senderId" to project["project_number"].toString(),
        )
    } else emptyMap()
    val ruStoreProjectId = providers.gradleProperty("staffRuStoreProjectId").orNull
        ?: File(staffHome, "rustore-push-project-id").takeIf { it.isFile }?.readText()?.trim().orEmpty()
    fun quoted(value: String?): String {
        val text = value.orEmpty()
        require(Regex("^[A-Za-z0-9:._-]*$").matches(text)) { "Unexpected character in push configuration" }
        return "\"$text\""
    }
    defaultConfig {
        buildConfigField("String", "PUSH_FIREBASE_APP_ID", quoted(firebase["appId"]))
        buildConfigField("String", "PUSH_FIREBASE_API_KEY", quoted(firebase["apiKey"]))
        buildConfigField("String", "PUSH_FIREBASE_PROJECT_ID", quoted(firebase["projectId"]))
        buildConfigField("String", "PUSH_FIREBASE_SENDER_ID", quoted(firebase["senderId"]))
        buildConfigField("String", "PUSH_RUSTORE_PROJECT_ID", quoted(ruStoreProjectId))
    }
    buildTypes {
        getByName("debug") { buildConfigField("String", "STAFF_SERVER_URL", serverUrlField("https://urbelyx.sky-guide.ru:8443")) }
        getByName("release") {
            signingConfig = signingConfigs.getByName("staffRelease")
            buildConfigField("String", "STAFF_SERVER_URL", serverUrlField("https://urbelyx.sky-guide.ru:8443"))
        }
    }

    // Папка с build-commit.txt; сам шаг запускается до сборки (ниже, preBuild) — одной srcDir его не запустить.
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/build-commit"))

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
    implementation(project(":core:brand"))
    implementation(project(":core:network"))
    implementation(project(":core:offline"))
    implementation(project(":core:design"))
    implementation(project(":core:push"))
    implementation(project(":feature:work"))
    debugImplementation(project(":feature:demo"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.biometric:biometric:1.1.0")
    // biometric 1.1.0 pulls Fragment 1.2.5. MainActivity is a FragmentActivity and uses the ActivityResult API
    // (notification permission, Android 13+); before Fragment 1.3.0 the permission result may not be delivered.
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.work:work-runtime-ktx:2.10.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

tasks.named("preBuild") { dependsOn(writeBuildCommit) }
