import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.nimbus"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.nimbus"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        // weather API key from .env (gitignored); only key-safe characters, so it can't break the generated code
        val env = rootProject.file(".env").takeIf { it.exists() }?.readLines().orEmpty()
            .filter { "=" in it && !it.trimStart().startsWith("#") }
            .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim().trim('"') }
        buildConfigField("String", "PIRATE_WEATHER_KEY", "\"${env["PIRATE_WEATHER_KEY"].orEmpty().filter { it.isLetterOrDigit() || it in "-_" }}\"")
    }
    // release key lives outside the repo; keystore.properties (gitignored) points to it
    val keys = Properties().apply {
        rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    signingConfigs {
        create("release") {
            if (keys.isNotEmpty()) {
                storeFile = file(keys.getProperty("storeFile"))
                storePassword = keys.getProperty("storePassword")
                keyAlias = keys.getProperty("keyAlias")
                keyPassword = keys.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("release")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.02.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.window:window:1.5.0")
    implementation("androidx.work:work-runtime:2.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // android.jar only has stubs of org.json
}
