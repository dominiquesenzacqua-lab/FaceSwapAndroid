plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.faceswapandroid"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.faceswapandroid"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
        viewBinding = true
    }

    androidResources {
        noCompress += listOf("onnx", "bin")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.activity:activity-ktx:1.9.2")

    // ONNX Runtime pour exécuter les modèles IA sur le téléphone
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.19.2")

    // OpenCV pour l'alignement affine et le recollement des visages
    implementation("org.opencv:opencv:4.10.0")

    // Coroutines pour lancer le calcul IA en arrière-plan
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
