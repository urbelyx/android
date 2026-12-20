plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Plain domain types shared by every role module: no UI, no network, no storage.
android {
    namespace = "ru.urbelyx.staff.model"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
