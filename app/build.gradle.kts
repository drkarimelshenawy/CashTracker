import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Permanently pin the public AppCore lease verification key. The signing
// secret remains exclusively on the licensing Worker, never in the app.
val licenseKeyFile = rootProject.file("licensing-public-key.properties")
val licenseKey = Properties().apply { licenseKeyFile.inputStream().use { load(it) } }
val licensingKid = requireNotNull(licenseKey.getProperty("kid")).trim()
val licensingSpki = requireNotNull(licenseKey.getProperty("spki")).trim()
require(licensingKid.matches(Regex("[A-Za-z0-9_-]{1,64}")))
require(licensingSpki.matches(Regex("[A-Za-z0-9_-]{1,2048}")))
providers.gradleProperty("cashtrackerLicensingKid").orNull?.let { require(it == licensingKid) { "AppCore signing key ID mismatch" } }
providers.gradleProperty("cashtrackerLicensingSpki").orNull?.let { require(it == licensingSpki) { "AppCore public signing key mismatch" } }
val appCoreConfigured = providers.gradleProperty("cashtrackerAppCore").orNull == "true"
if(appCoreConfigured) {
    val config = file("google-services.json")
    require(config.isFile) { "CashTracker Firebase registration is required" }
    val json = groovy.json.JsonSlurper().parse(config) as Map<*, *>
    val project = json["project_info"] as? Map<*, *>
    val clients = json["client"] as? List<*>
    val matching = clients.orEmpty().mapNotNull { it as? Map<*, *> }.filter {
        val info = it["client_info"] as? Map<*, *>
        (info?.get("android_client_info") as? Map<*, *>)?.get("package_name") == "com.cashtracker.app"
    }
    require(project?.get("project_id") == "appcore-2026" && matching.size == 1) { "Use CashTracker's own registration in AppCore" }
    apply(plugin="com.google.gms.google-services")
}
android {
    namespace = "com.cashtracker.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.cashtracker.app"
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 11
        versionName = "1.0.10"
        buildConfigField("boolean","APPCORE_CONFIGURED",appCoreConfigured.toString())
        buildConfigField("String","LICENSING_KID","\"$licensingKid\"")
        buildConfigField("String","LICENSING_SPKI","\"$licensingSpki\"")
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
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-messaging")
    implementation("androidx.core:core:1.16.0")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.google.android.play:integrity:1.6.0")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
