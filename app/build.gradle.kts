plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.tvsaya.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tvsaya.app"
        minSdk = 24        // paling rendah Android 7
        targetSdk = 34
        versionCode = 1    // naikkan setiap merilis versi baru
        versionName = "1.0"
    }

    // Tanda tangan khusus latihan, supaya APK baru bisa menimpa yang lama.
    // Jangan dipakai untuk aplikasi yang dirilis ke publik.
    signingConfigs {
        getByName("debug") {
            storeFile = file("latihan.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Media3/ExoPlayer: komponen pemutar video dari Google
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    // Coil: mengunduh dan menampilkan gambar dari internet (untuk logo)
    implementation("io.coil-kt:coil:2.7.0")
}
