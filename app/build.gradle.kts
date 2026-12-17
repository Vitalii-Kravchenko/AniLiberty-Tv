import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Приложение для Android TV / Google TV. Kotlin встроен в AGP 9, отдельный плагин kotlin-android не нужен.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.baselineprofile)
}

// Подпись релиза: ключ и пароли берутся из keystore.properties (локально) или переменных окружения (CI).
val signingProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String): String? = signingProps.getProperty(key) ?: System.getenv(key.uppercase().replace('.', '_'))

android {
    namespace = "com.anilibertytv.box"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.anilibertytv.box"
        minSdk = 26
        targetSdk = 37
        // версия приходит из тега релиза: ./gradlew -PappVersion=0.4.0 (CI, §6.9); локально — 0.1.0
        val appVersion = providers.gradleProperty("appVersion").getOrElse("0.1.0")
        val (major, minor, patch) = appVersion.substringBefore('-').split('.').map { it.toInt() }
        versionCode = major * 10000 + minor * 100 + patch
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // сервер отчётов о проблемах (§6.8, tools/reports-worker): адрес Worker из переменной REPORTS_URL;
        // пусто — отчёт открывается QR-кодом как готовая задача GitHub
        val reportsUrl = providers.gradleProperty("reportsUrl").orElse(providers.environmentVariable("REPORTS_URL")).getOrElse("")
        buildConfigField("String", "REPORTS_URL", "\"${reportsUrl.trimEnd('/')}\"")
        buildConfigField("String", "REPORTS_REPO", "\"Vitalii-Kravchenko/AniLiberty-Tv\"")
    }

    // интерфейс только на русском (§3.4): переводы библиотек на другие языки в APK не нужны
    androidResources { localeFilters += listOf("ru") }

    signingConfigs {
        create("release") {
            val path = signingValue("release.store.file")
            if (path != null) {
                storeFile = file(path)
                storePassword = signingValue("release.store.password")
                keyAlias = signingValue("release.key.alias")
                keyPassword = signingValue("release.key.password")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // отладочную сборку нельзя обновить релизом (другой пакет и подпись): только проверяем
            buildConfigField("boolean", "UPDATES_INSTALLABLE", "false")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField("boolean", "UPDATES_INSTALLABLE", "true")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // без ключа (например, в форке) релиз подписывается отладочным ключом, чтобы сборка не падала
            signingConfig = if (signingValue("release.store.file") != null) signingConfigs.getByName("release")
            else signingConfigs.getByName("debug")
        }
    }

    // только ARM: приставки и телевизоры (Xiaomi TV Box S, Chromecast, Shield и т. п.)
    splits {
        abi { isEnable = false }
    }
    defaultConfig {
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            // профиль запуска снимается на эмуляторе x86 в CI (-Paniliberty.x86=true); в релиз не попадает
            if (providers.gradleProperty("aniliberty.x86").isPresent) abiFilters += listOf("x86", "x86_64")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    // язык закреплён русский (AppLocale): если когда-нибудь будет AAB, русские ресурсы не должны уехать в отдельный сплит
    bundle {
        language { enableSplit = false }
    }
    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
        // приложение только для ТВ: ChromeOS и плотности mdpi/hdpi не нужны (баннер есть в xhdpi и xxxhdpi)
        disable += listOf("ChromeOsAbiSupport", "IconMissingDensityFolder")
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

composeCompiler {
    // неизменяемые классы shared и java.time — стабильные (сравнение по equals, а не по ссылке)
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("app/compose-stability.conf"))
    // Отчёты компилятора Compose (§10.1 этап 6): ./gradlew :app:compileReleaseKotlin --rerun -Paniliberty.composeReports
    // → app/build/compose_compiler. Какие параметры нестабильны и какие функции не пропускаются.
    if (providers.gradleProperty("aniliberty.composeReports").isPresent) {
        reportsDestination = layout.buildDirectory.dir("compose_compiler")
        metricsDestination = layout.buildDirectory.dir("compose_compiler")
    }
}

dependencies {
    implementation(project(":shared"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.tvprovider)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.ktor.client.okhttp)
    implementation(libs.androidx.metrics.performance)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.session)
    implementation(libs.media3.ui.compose)
    // кадры при перемотке (§14.1 п.8)
    implementation(libs.media3.inspector.frame)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.zxing.core)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Hilt 2.61 ещё не знает метаданные Kotlin 2.5 — подкладываем свежую библиотеку
    ksp(libs.kotlin.metadata.jvm)
    annotationProcessor(libs.kotlin.metadata.jvm)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // профиль запуска (этап 6г): снимается модулем :baselineprofile, ставится ProfileInstaller
    baselineProfile(project(":baselineprofile"))
    implementation(libs.androidx.profileinstaller)
    // утечки памяти — только в debug-сборке (чек-лист §8); в релиз не попадает
    debugImplementation(libs.leakcanary)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
}

baselineProfile {
    // профиль снимаем вручную (workflow «Baseline Profile» или с приставки), а не при каждой сборке
    automaticGenerationDuringBuild = false
    saveInSrc = true
    // один профиль на все сборки: app/src/main/generated/baselineProfiles/
    mergeIntoMain = true
}
