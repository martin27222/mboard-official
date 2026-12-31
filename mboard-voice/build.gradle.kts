// Zusatz-App „MBoard Voice“: hält Internet, Anbieter, Schlüssel und Prompts, damit die Tastatur ohne Internet bleibt.
import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    kotlin("plugin.compose") version "2.4.0"
}

// Lokale Spracherkennung: sherpa-onnx (Apache-2.0) mit ONNX Runtime (MIT).
// WHY Download statt Maven: das Android-Paket gibt es nur auf GitHub-Releases; Version und SHA-256 fest, eine andere Datei bricht den Bau ab.
val sherpaVersion = "1.12.36"
val sherpaSha256 = "f75a32a094e50080f1ffeb89d01b34bc9b52fbf1e2b48516bf676a0ac723c577"
val sherpaAar: File = layout.buildDirectory.file("sherpa/sherpa-onnx-$sherpaVersion.aar").get().asFile
val fetchSherpa = tasks.register("fetchSherpa") {
    // WHY lokale Kopien: der Konfigurations-Cache speichert keine Verweise auf das Skript
    val aar: File = sherpaAar
    val sha: String = sherpaSha256
    val url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar"
    inputs.property("sha256", sha) // WHY: eine geänderte Prüfsumme lädt neu statt „UP-TO-DATE“
    inputs.property("url", url)
    outputs.file(aar)
    doLast {
        val hex = { file: File -> MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) } }
        if (aar.exists() && hex(aar) == sha) return@doLast
        aar.parentFile.mkdirs()
        URI(url).toURL().openStream().use { input -> aar.outputStream().use { input.copyTo(it) } }
        if (hex(aar) != sha) {
            aar.delete()
            error("sherpa-onnx: Prüfsumme falsch")
        }
    }
}

android {
    namespace = "io.github.martin27222.mboard.voice"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.martin27222.mboard.voice" // gleich MBOARD_VOICE_PACKAGE in app/build.gradle.kts; später nicht änderbar ohne Neuinstallation
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        // WHY nur arm64: die native Bibliothek je Architektur machte das APK um je rund 25 MB größer; Pixel und fast alle Geräte seit 2017 sind arm64
        ndk { abiFilters += "arm64-v8a" }
        // Gleiche Zählung wie :app, damit Obtainium jedes Release als Update erkennt (README_RELEASE.md)
        System.getenv("MBOARD_BUILD_NUMBER")?.toInt()?.let { build ->
            val commit = System.getenv("MBOARD_SOURCE_COMMIT") ?: error("MBOARD_SOURCE_COMMIT fehlt (CI setzt es neben MBOARD_BUILD_NUMBER)")
            versionCode = build
            versionName = "$versionName.$build-$commit"
        }
    }

    // WHY derselbe Schlüssel wie :app: Tastatur und Zusatz-App erkennen einander nur an der gleichen Signatur
    val mboardKeystore = System.getenv("MBOARD_KEYSTORE_FILE")
    signingConfigs {
        if (mboardKeystore != null) {
            create("mboard") {
                storeFile = file(mboardKeystore)
                storePassword = System.getenv("MBOARD_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MBOARD_KEY_ALIAS")
                keyPassword = System.getenv("MBOARD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (mboardKeystore != null) "mboard" else "debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // „MBoard Voice beta“ für die Test-App „MBoard beta“: wie release, eigene Paket-ID (= MBOARD_VOICE_PACKAGE der beta in app/build.gradle.kts).
        //     WHY: beta und mboard-official zählen getrennt; mit einer Paket-ID scheiterte der Wechsel der Quelle als Downgrade.
        create("beta") {
            initWith(getByName("release"))
            applicationIdSuffix = ".beta"
        }
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // WHY release: geprüft wird, was ausgeliefert wird; AGP legt Unit-Tests nur für diese eine Bau-Art an
    testBuildType = "release"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // WHY: die Kotlin-Schnittstelle braucht nur libsherpa-onnx-jni und libonnxruntime (readelf NEEDED); die C- und C++-Schnittstellen sparen 5 MB
        jniLibs.excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// Versionen wie :app
dependencies {
    implementation(project(":mboard-core")) // nur VoiceContract
    implementation(project(":mboard-voice-core"))
    implementation("androidx.core:core-ktx:1.17.0")
    implementation(platform("androidx.compose:compose-bom:2025.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("sh.calvin.reorderable:reorderable:3.1.0")
    implementation(files(sherpaAar).builtBy(fetchSherpa))

    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:core:1.7.0")
}
