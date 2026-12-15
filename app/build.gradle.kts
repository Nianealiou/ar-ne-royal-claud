plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aistudio.areneroyale.kxmpzq"
        val ciVersionCode = (findProperty("overrideVersionCode") as String?)?.toIntOrNull()
        val ciVersionName = (findProperty("overrideVersionName") as String?)?.trim()?.takeIf { it.isNotEmpty() }
        val ciGitSha = (findProperty("overrideGitSha") as String?)?.trim().orEmpty()
        val buildTimeMs = System.currentTimeMillis()
        minSdk = (findProperty("overrideMinSdk") as String?)?.toIntOrNull() ?: 23
        targetSdk = (findProperty("overrideTargetSdk") as String?)?.toIntOrNull() ?: 34
        versionCode = ciVersionCode ?: 4
        versionName = ciVersionName ?: "8.4"
        val abiProp = (findProperty("overrideAbiFilters") as String?)?.trim().orEmpty()
        val abis = if (abiProp.isNotEmpty()) {
            abiProp.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            listOf("armeabi-v7a", "arm64-v8a")
        }
        ndk {
            abiFilters.clear()
            abiFilters.addAll(abis)
        }
        buildConfigField("String", "GITHUB_REPO", "\"Nianealiou/ar-ne-royal-claud\"")
        buildConfigField("String", "GIT_SHA", "\"$ciGitSha\"")
        buildConfigField("long", "BUILD_TIME_MS", "${buildTimeMs}L")
    }

    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("debug.keystore")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("debug")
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

    androidResources {
        noCompress += listOf("glb", "json", "ogg")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
}
