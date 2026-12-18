plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "mn.tuslah"
    compileSdk = 34

    defaultConfig {
        applicationId = "mn.tuslah"
        minSdk = 26
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        // Монгол хоолойн загварыг татах GitHub repo
        buildConfigField("String", "REPO", "\"" + (System.getenv("GITHUB_REPOSITORY") ?: "altangerelmolomjamts992-wq/tuslah") + "\"")
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildFeatures { buildConfig = true }

    // Нэг ижил түлхүүрээр гарын үсэг зурвал шинэ хувилбар хуучнаа дарж суулгана.
    // GitHub Secrets дээр SIGNING_KEYSTORE_BASE64 ... тохируулаагүй бол debug түлхүүр ашиглана.
    val ksPath = System.getenv("SIGNING_KEYSTORE_PATH")
    signingConfigs {
        if (ksPath != null) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (ksPath != null) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // Монгол хоолойг утсан дээр ажиллуулах (ONNX Runtime)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
}
