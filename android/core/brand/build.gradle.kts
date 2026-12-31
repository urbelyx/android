plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Название, логотип и значки, которые видят люди. Один набор — одна папка src/<набор>, выбирает сборка: -PstaffBrand=yadro.
// Пакет приложения, подпись, адрес ядра и метки QR-кодов от набора не зависят.
val brand = providers.gradleProperty("staffBrand").getOrElse("urbelyx")
require(file("src/$brand/res").isDirectory) { "Нет набора названия и рисунков «$brand»: ждали папку core/brand/src/$brand" }

android {
    namespace = "ru.urbelyx.staff.brand"
    compileSdk = 35
    defaultConfig { minSdk = 26 }
    sourceSets.getByName("main") {
        java.srcDir("src/$brand/java")
        res.srcDir("src/$brand/res")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

// BrandKitsTest читает все наборы и тексты всех модулей. Без этой строки Gradle отдал бы прошлый результат, когда поменяли их, а не этот модуль.
tasks.withType<Test>().configureEach {
    inputs.files(fileTree(rootDir) { include("**/src/main/**/*.kt", "**/src/main/**/*.xml", "core/brand/src/**"); exclude("**/build/**") })
        .withPropertyName("textsOfAllModules").withPathSensitivity(PathSensitivity.RELATIVE)
}
