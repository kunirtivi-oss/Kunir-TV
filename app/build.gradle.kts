import groovy.json.JsonSlurper

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Nomor versi dibaca dari versi.json di halaman depan repositori.
val isiVersi = JsonSlurper().parse(rootProject.file("versi.json")) as Map<*, *>
val nomorVersi = isiVersi["versi"].toString()
require(Regex("\\d+\\.\\d{1,2}\\.\\d{1,2}").matches(nomorVersi)) {
    "Nomor di versi.json harus berbentuk angka.angka.angka, misalnya 1.2.0"
}
val (besar, sedang, kecil) = nomorVersi.split(".").map { it.toInt() }

android {
    namespace = "com.tvsaya.app"
    compileSdk = 35

    defaultConfig {
        // Identitas aplikasi. Jangan diubah lagi setelah dibagikan ke pengguna.
        applicationId = "com.kunirtivi.app"
        minSdk = 24        // paling rendah Android 7
        targetSdk = 34
        versionCode = besar * 10000 + sedang * 100 + kecil
        versionName = nomorVersi

        // Alamat repositori, diisi otomatis oleh GitHub saat merakit.
        resValue(
            "string", "repositori",
            System.getenv("GITHUB_REPOSITORY") ?: "kunirtivi-oss/Kunir-TV"
        )
    }

    // Tanda tangan rilis. Kuncinya disimpan di GitHub Secrets, bukan di repositori.
    val fileKunci = System.getenv("KUNCI_FILE")
    val sandiKunci = System.getenv("KUNCI_SANDI")
    if (fileKunci != null) {
        signingConfigs {
            create("rilis") {
                storeFile = file(fileKunci)
                storePassword = sandiKunci
                keyAlias = "kunirtv"
                keyPassword = sandiKunci
            }
        }
        buildTypes {
            getByName("release") {
                signingConfig = signingConfigs.getByName("rilis")
            }
        }
    }

    lint {
        checkReleaseBuilds = false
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
    implementation("androidx.media3:media3-exoplayer-dash:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    // Coil: mengunduh dan menampilkan gambar dari internet (untuk logo)
    implementation("io.coil-kt:coil:2.7.0")
}
