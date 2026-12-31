// Профиль запуска (Baseline Profile) и замеры (Macrobenchmark), этап 6г, PLAN §6.6, §8.
// Тесты идут на устройстве или эмуляторе против release-сборки приложения:
//   профиль — ./gradlew :app:generateReleaseBaselineProfile (в CI — workflow «Baseline Profile»),
//   замеры  — ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.anilibertytv.box.baselineprofile"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // снимать профиль без root можно с Android 9 (на 13+ — без дополнительных шагов)
        // проверкам на Android TV 8 профиль не нужен (reports-check.yml)
        minSdk = if (providers.gradleProperty("oldTv").orNull == "true") 26 else 28
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    targetProjectPath = ":app"
}

baselineProfile {
    // приставка по USB/Wi-Fi или эмулятор CI — то, что подключено к adb
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
