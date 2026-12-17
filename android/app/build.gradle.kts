// Módulo do aplicativo.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.musicas"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.musicas"
        minSdk = 29          // Android 10: MediaStore com RELATIVE_PATH (pasta de cada música)
        targetSdk = 35
        versionCode = 2
        versionName = "0.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Por enquanto assina com a chave de teste (só para instalar no próprio celular)
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)          // telas + voltar

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.icons)              // ícones vetoriais (SVG), nunca emoji
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.media3.exoplayer)                    // toca o .opus
    implementation(libs.media3.session)                      // notificação, tela de bloqueio, Bluetooth
    implementation(libs.androidx.palette)                    // cor da capa

    testImplementation(libs.junit)
}
