plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.cashtracker.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.cashtracker.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }
    signingConfigs {
        val keyPath = System.getenv("CASHTRACKER_KEYSTORE")
        if (!keyPath.isNullOrBlank()) {
            create("permanent") {
                storeFile = file(keyPath)
                storePassword = requireNotNull(System.getenv("CASHTRACKER_STORE_PASSWORD"))
                keyAlias = requireNotNull(System.getenv("CASHTRACKER_KEY_ALIAS"))
                keyPassword = System.getenv("CASHTRACKER_KEY_PASSWORD") ?: storePassword
            }
        }
    }
    buildTypes {
        if (signingConfigs.findByName("permanent") != null) {
            getByName("release").signingConfig = signingConfigs.getByName("permanent")
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("androidx.core:core:1.16.0")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    testImplementation("junit:junit:4.13.2")
}
