plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.mychat"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.mychat"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true // Enable code shrinking
            isShrinkResources = true // Enable resource shrinking
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // Enable ABI splits to reduce APK size
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = false // Do not generate a universal APK
        }
    }
}

dependencies {
    implementation(libs.drawerlayout)
    implementation(libs.photoview)
    implementation (libs.github.glide)
    annotationProcessor (libs.compiler)
    implementation (libs.recyclerview)
    implementation (libs.cardview)
    implementation (libs.zego.uikit.prebuilt.call.android)
    implementation(libs.appcompat)
    implementation(libs.material)
    implementation(libs.activity)
    implementation(libs.constraintlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.ext.junit)
    androidTestImplementation(libs.espresso.core)
}