plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Firebase (YZ düzenleme) yalnızca google-services.json eklendiğinde etkinleşir.
// Dosya yoksa uygulama yine derlenir; YZ düzenleme "kullanılamıyor" görünür.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "com.clkyigit.isikkocu"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.clkyigit.nayspic"
        minSdk = 29
        targetSdk = 36
        versionCode = 4
        versionName = "1.2"
    }

    signingConfigs {
        getByName("debug") {
            // Sabit test anahtarı: her test APK'sı öncekinin üzerine kurulabilir (veriler silinmez)
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val camerax = "1.4.2"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    // Yüz algılama — model Google Play Hizmetleri'nden gelir (uygulama boyutu küçük kalır)
    implementation("com.google.android.gms:play-services-mlkit-face-detection:17.1.0")

    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.core:core-ktx:1.16.0")

    // Pro: tek seferlik satın alma
    implementation("com.android.billingclient:billing-ktx:8.3.0")

    // YZ düzenleme: Firebase (giriş, App Check, sunucu fonksiyonları)
    implementation(platform("com.google.firebase:firebase-bom:34.0.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-functions")
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
    debugImplementation("com.google.firebase:firebase-appcheck-debug")
    // Google ile giriş (Credential Manager)
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // Kişi seçimi: cihaz üzerinde özne (kişi) maskeleme
    implementation("com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1")
}
