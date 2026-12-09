import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing lives outside the repo: local.properties (git-ignored) or environment
// variables. Without it the release build falls back to the debug key so it still installs.
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(name: String): String? =
    localProperties.getProperty(name) ?: System.getenv(name)

val releaseStoreFile = signingValue("RELEASE_STORE_FILE")
val releaseStorePassword = signingValue("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = signingValue("RELEASE_KEY_ALIAS")
val releaseKeyPassword = signingValue("RELEASE_KEY_PASSWORD")
val hasReleaseSigning = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword,
).all { !it.isNullOrBlank() }
val allowDebugSigning = providers.gradleProperty("allowDebugSigning").isPresent

// Only a real release package needs real signing: debug builds must keep working without it.
gradle.taskGraph.whenReady {
    if (!hasReleaseSigning && !allowDebugSigning && allTasks.any { it.name.startsWith("packageRelease") }) {
        throw GradleException(
            "Release signing is not configured: set RELEASE_STORE_FILE, RELEASE_STORE_PASSWORD, " +
                "RELEASE_KEY_ALIAS and RELEASE_KEY_PASSWORD in local.properties or the environment, " +
                "or pass -PallowDebugSigning to sign with the debug key.",
        )
    }
}

android {
    namespace = "com.kenznguyen.btcchart"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.kenznguyen.btcchart"
        minSdk = 24
        targetSdk = 37
        // Tags override these: -PversionCode=... -PversionName=...
        versionCode = providers.gradleProperty("versionCode").getOrNull()?.toIntOrNull() ?: 3
        versionName = providers.gradleProperty("versionName").getOrNull() ?: "1.2.0"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = when {
                hasReleaseSigning -> signingConfigs.getByName("release")
                allowDebugSigning -> signingConfigs.getByName("debug")
                else -> null
            }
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
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    // Real org.json on the JVM: android.jar only ships throwing stubs for unit tests.
    testImplementation(libs.org.json)
}
