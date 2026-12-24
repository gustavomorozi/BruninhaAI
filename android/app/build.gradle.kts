plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Assinatura própria só por variáveis de ambiente: a keystore nunca entra no repositório.
val keystore: String? = System.getenv("BRUNINHA_KEYSTORE")?.takeIf { it.isNotBlank() }

android {
    namespace = "ai.bruninha.app"
    compileSdk {
        version = release(37) { minorApiLevel = 1 } // exigido pelo Compose
    }

    defaultConfig {
        applicationId = "io.github.gustavomorozi.bruninha"
        minSdk = 26
        targetSdk = 36
        versionCode = 24
        versionName = "0.8.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (keystore != null) {
            create("propria") {
                storeFile = file(keystore)
                storePassword = System.getenv("BRUNINHA_KEYSTORE_SENHA")
                keyAlias = System.getenv("BRUNINHA_CHAVE_NOME")
                keyPassword = System.getenv("BRUNINHA_CHAVE_SENHA")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") } // o emulador usa o debug, com todas
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sem keystore: APK de teste, com a chave de depuração, mas sem ser depurável.
            signingConfig = signingConfigs.getByName(if (keystore != null) "propria" else "debug")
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
    lint {
        abortOnError = true
        checkReleaseBuilds = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

dependencies {
    val compose = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(compose)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.webkit:webkit:1.14.0") // o Home Assistant dentro do app
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")

    for (parte in listOf("camera2", "lifecycle", "view")) implementation("androidx.camera:camera-$parte:1.7.0") // Modo Visão
    implementation("com.alphacephei:vosk-android:0.3.75") // o nome é reconhecido dentro do celular
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")

    androidTestImplementation(compose)
    androidTestImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
