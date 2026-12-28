pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // RuStore Push SDK (адрес из документации RuStore; старый artifactory может перестать работать).
        maven {
            url = uri("https://nexus-external.rustore.ru/repository/maven-rustore-exposed/")
            content { includeGroupByRegex("ru\\.rustore.*") }
        }
    }
}

rootProject.name = "UrbelyxStaff"
include(":app", ":core:brand", ":core:model", ":core:network", ":core:offline", ":core:design", ":core:push", ":feature:work", ":feature:demo")
