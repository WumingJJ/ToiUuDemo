plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "vn.edu.kma.nhom5.toiuu"
    compileSdk = 35

    defaultConfig {
        applicationId = "vn.edu.kma.nhom5.toiuu"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        debug {
            // Emulator thay may host bang 10.0.2.2. HTTP chi duoc phep o ban debug (src/debug/res/xml).
            buildConfigField("String", "BASE_URL", "\"http://10.0.2.2:8000\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "BASE_URL", "\"https://example.invalid\"")
        }
        // Ban gui cho ban be: goi backend tren VPS qua HTTPS (khong co cau hinh cho phep HTTP).
        // Ky bang debug keystore de cai truc tiep; cai song song duoc voi ban debug nho applicationIdSuffix.
        create("vps") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".vps"
            matchingFallbacks += listOf("debug")
            buildConfigField("String", "BASE_URL", "\"https://toiuu-168-107-81-20.sslip.io\"")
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
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
