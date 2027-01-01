plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.anurag.dastavez"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.anurag.dastavez"
        minSdk = 28
        targetSdk = 35
        versionCode = 23
        versionName = "0.9.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Phones, plus the virtual phone that runs the tests.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // Set by GitHub Actions. With one permanent key, updates install without losing data.
    val keystore: String? = System.getenv("DASTAVEZ_KEYSTORE")
    if (!keystore.isNullOrBlank()) {
        signingConfigs.getByName("debug") {
            storeFile = file(keystore)
            storePassword = System.getenv("DASTAVEZ_KEYSTORE_PASSWORD")
            keyAlias = "dastavez"
            keyPassword = System.getenv("DASTAVEZ_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            // The same key as the test builds, so it installs over them and keeps the papers.
            // Without the key there is no signature, because an app signed with a throwaway key could never be updated.
            signingConfig = if (keystore.isNullOrBlank()) null else signingConfigs.getByName("debug")
            // Shrinking could remove parts of the model library, which is called by name. Size matters less than that.
            isMinifyEnabled = false
        }
    }
    dependenciesInfo { includeInApk = false }
    // Android's checker cannot read the model library, which is built with newer tools.
    lint { checkReleaseBuilds = false }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs { pickFirsts += "**/libc++_shared.so" }
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    implementation(project(":core"))

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.biometric:biometric:1.1.0")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Runs the optional on-phone model. It is built with a newer Kotlin than this app, so it is packed into the app
    // but kept away from the compiler (runtimeOnly), and its own Kotlin libraries are left out. See GemmaEngine.kt.
    runtimeOnly("com.google.ai.edge.litertlm:litertlm-android:0.20.1") {
        exclude(group = "org.jetbrains.kotlin")
        exclude(group = "org.jetbrains.kotlinx")
    }

    // The bundled model works offline from the first launch.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
