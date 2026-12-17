// Maven Central иногда отвечает 429 общим адресам (GitHub Actions) — сначала берём то же самое с зеркала Google
val centralMirror = "https://maven-central.storage-download.googleapis.com/maven2"

pluginManagement {
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven(centralMirror)
        mavenCentral()
    }
}

rootProject.name = "AniLiberty-Tv"
include(":shared", ":app", ":baselineprofile")
