import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.drts.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.drts.launcher"
        minSdk = 26
        targetSdk = 34
        versionCode = 27
        versionName = "1.5.10"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // личный сайдлоад: release подписывается тем же debug-ключом,
            // чтобы обновления ставились поверх и настройки не терялись
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Home Assistant (адрес + токен) — из local.properties, в чат/логи не попадает.
    val lp = Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun escape(v: String) = v.replace("\\", "\\\\").replace("\"", "\\\"")
    defaultConfig {
        buildConfigField("String", "HA_URL", "\"${escape(lp.getProperty("HA_URL", ""))}\"")
        buildConfigField("String", "HA_TOKEN", "\"${escape(lp.getProperty("HA_TOKEN", ""))}\"")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
}
