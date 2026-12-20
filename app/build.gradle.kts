import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.pridgey.homeslice"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pridgey.homeslice"
        minSdk = 31
        targetSdk = 35
        // CI passes the run number so every build installs as an update.
        val build = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "0.1.$build"
    }

    // The signing key never lives in the repo. CI gets it from secrets (SIGNING_* env vars);
    // locally it's read from ~/.android/homeslice-signing/homeslice-signing.properties if present
    // (scripts/setup-signing.sh writes both). Without either, builds use Android's standard
    // debug key and can't update a copy installed from CI.
    val signing: Map<String, String>? = run {
        val env = System.getenv()
        if (!env["SIGNING_STORE_FILE"].isNullOrBlank()) {
            mapOf(
                "storeFile" to env.getValue("SIGNING_STORE_FILE"),
                "storePassword" to env["SIGNING_STORE_PASSWORD"].orEmpty(),
                "keyAlias" to env["SIGNING_KEY_ALIAS"].orEmpty(),
                "keyPassword" to env["SIGNING_KEY_PASSWORD"].orEmpty(),
            )
        } else {
            val f = file("${System.getProperty("user.home")}/.android/homeslice-signing/homeslice-signing.properties")
            if (f.exists()) {
                Properties().apply { f.inputStream().use { load(it) } }
                    .entries.associate { it.key.toString() to it.value.toString() }
            } else {
                null
            }
        }
    }
    signingConfigs {
        if (signing != null) {
            create("homeslice") {
                storeFile = file(signing.getValue("storeFile"))
                storePassword = signing["storePassword"]
                keyAlias = signing["keyAlias"]
                keyPassword = signing["keyPassword"]
            }
        }
    }

    buildTypes {
        debug {
            if (signing != null) signingConfig = signingConfigs.getByName("homeslice")
        }
        release {
            // Release + R8 is what makes Compose smooth; debug builds carry heavy runtime checks.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (signing != null) signingConfigs.getByName("homeslice") else signingConfigs.getByName("debug")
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
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.window)
}
