import com.android.build.api.variant.ApplicationVariant

plugins {
    id("com.android.application")
    kotlin("plugin.serialization") version "2.4.0"
    kotlin("plugin.compose") version "2.4.0"
}

android {
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.martin27222.mboard" // MBOARD: eigene Paket-ID (upstream: helium314.keyboard)
        minSdk = 21
        targetSdk = 37
        versionCode = 4301
        versionName = "4.3-beta2"
        // MBOARD: CI-Laufnummer in Version, damit Obtainium/Android jedes Release als Update erkennen.
        //     Dazu der MBoard-Commit (7 Zeichen).  WHY: Beta und mboard-official zählen getrennt; gleicher Commit = gleicher Code.
        System.getenv("MBOARD_BUILD_NUMBER")?.toInt()?.let { build ->
            val commit = System.getenv("MBOARD_SOURCE_COMMIT")?.takeIf { Regex("[0-9a-f]{7}").matches(it) }
                ?: error("MBOARD_SOURCE_COMMIT fehlt oder ist keine 7-stellige Commit-Kennung (CI setzt es neben MBOARD_BUILD_NUMBER)")
            versionCode = versionCode!! * 1000 + build
            versionName = "$versionName-mboard.$build-$commit"
        }
        // MBOARD: Paket der Zusatz-App „MBoard Voice“; beta überschreibt es (README_MBOARD_SPRECHEN.md).
        mboardVoicePackage("io.github.martin27222.mboard.voice")
        ndk {
            abiFilters.clear()
            // MBOARD: nur arm64 (upstream: armeabi-v7a, arm64-v8a, x86, x86_64).  WHY: alle Zielgeräte arm64, APK -1,3 MB, C++-Bau 1 statt 4×
            abiFilters.addAll(listOf("arm64-v8a"))
        }
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }

    // MBOARD: festes Signatur-Zertifikat aus CI-Secrets, damit Updates ueber vorherige Versionen installierbar sind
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
            // MBOARD: ohne Secrets Debug-Signatur, damit die APK trotzdem installierbar ist
            signingConfig = if (mboardKeystore != null) signingConfigs.getByName("mboard") else signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
        }
        // MBOARD: Test-App „MBoard beta“ neben der veröffentlichten: alles wie release, nur eigene Paket-ID.
        //     WHY: prüft genau das, was veröffentlicht wird (nicht debuggable, keine Debug-Logs); eigene ID → beide Apps parallel installierbar.
        create("beta") {
            initWith(getByName("release"))
            applicationIdSuffix = ".beta"
            mboardVoicePackage("io.github.martin27222.mboard.voice.beta") // MBOARD: „MBoard Voice beta“ (mboard-voice/build.gradle.kts)
        }
        // MBOARD: Sprechen (Rechte + Schalter) aus src/release auch in der Test-App.
        //     WHY nicht src/main: debug ist anders signiert, die Zusatz-App ließe sich dort ohnehin nicht verbinden.
        sourceSets.getByName("beta") {
            manifest.srcFile("src/release/AndroidManifest.xml")
            res.srcDir("src/release/res")
        }
        create("nouserlib") { // same as release, but does not allow the user to provide a library
            isMinifyEnabled = true
            isShrinkResources = false
            isDebuggable = false
            isJniDebuggable = false
        }
        debug {
            // "normal" debug has minify for smaller APK to fit the GitHub 25 MB limit when zipped
            // and for better performance in case users want to install a debug APK
            isMinifyEnabled = true
            isJniDebuggable = false
            applicationIdSuffix = ".debug"
        }
        create("runTests") { // build variant for running tests on CI that skips tests known to fail
            isMinifyEnabled = false
            isJniDebuggable = false
        }
        create("debugNoMinify") { // for faster builds in IDE
            isDebuggable = true
            isMinifyEnabled = false
            isJniDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            //isDefault = true // would be nice as default, but breaks unit test handling in Android Studio
        }

        androidComponents.onVariants { variant: ApplicationVariant ->
            if (variant.buildType == "debug") {
                // got a little too big for GitHub after some dependency upgrades, so we remove the largest dictionary
                variant.androidResources.ignoreAssetsPatterns = listOf("main_ro.dict")
                variant.proguardFiles = emptyList()
                //noinspection ProguardAndroidTxtUsage we intentionally use the "normal" file here
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/dontoptimize.pro"))
                variant.proguardFiles.add(project.layout.buildDirectory.file(project.buildFile.parent + "/proguard-rules.pro"))
            }
            // MBOARD: keine mitgelieferten Woerterbuecher (assets/dicts, 15 MB); Download ueber den Link in den Einstellungen
            //     (MBoardDictionaries).  WHY Ausschluss statt Loeschen: Upstream-Updates der Dateien bleiben konfliktfrei.
            //     Liste ersetzt die Standard-Muster, daher diese mit angegeben (Werte laut AGP-Doku AndroidResources.ignoreAssetsPatterns).
            variant.androidResources.ignoreAssetsPatterns = listOf(
                "!.svn", "!.git", "!.ds_store", "!*.scc", ".*", "<dir>_*", "!CVS", "!thumbs.db", "!picasa.ini", "!*~", "!<dir>dicts",
            )
            variant.outputs.forEach { output ->
                if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                    output.outputFileName = "MBoard_${defaultConfig.versionName}-${variant.buildType}.apk" // MBOARD: Dateiname
                }
            }
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }

    externalNativeBuild {
        ndkBuild {
            path = File("src/main/jni/Android.mk")
        }
    }
    ndkVersion = "28.0.13004108"

    packaging {
        jniLibs {
            // shrinks APK by 3 MB, zipped size unchanged
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // see https://github.com/HeliBorg/HeliBoard/issues/477
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    namespace = "helium314.keyboard.latin"
    // MBOARD: AGP 9 erzeugt Unit-Test-Tasks nur fuer testBuildType; ohne diese Zeile fehlt testRunTestsUnitTest (Upstream-Workflow "Test build" rot)
    testBuildType = "runTests"
    lint {
        abortOnError = true
    }
}

dependencies {
    // androidx
    implementation(project(":mboard-core")) // MBOARD: Bewertungsschicht (reines Kotlin)
    implementation("androidx.core:core-ktx:1.17.0") // 1.18.0 requires minSdk 23
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.autofill:autofill:1.3.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")

    // kotlin
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    // compose
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2025.11.01")) // newer requires minSdk 23
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    "debugNoMinifyImplementation"("androidx.compose.ui:ui-tooling")
    implementation("androidx.navigation:navigation-compose:2.9.8")
    implementation("sh.calvin.reorderable:reorderable:3.1.0") // for easier re-ordering
    implementation("com.github.skydoves:colorpicker-compose:1.1.3") // for user-defined colors, newer requires minSdk 23

    // test
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit")
    testImplementation("org.mockito:mockito-core:5.23.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test:runner:1.7.0")
    testImplementation("androidx.test:core:1.7.0")
}

// MBOARD: Paket der Zusatz-App für Manifest (${mboardVoicePackage}) und Code (BuildConfig.MBOARD_VOICE_PACKAGE).
//     WHY eine Stelle je Bau-Art: Rechte, Sichtbarkeit und Verbindung zeigen sonst auf verschiedene Apps.
fun com.android.build.api.dsl.VariantDimension.mboardVoicePackage(id: String) {
    manifestPlaceholders["mboardVoicePackage"] = id
    buildConfigField("String", "MBOARD_VOICE_PACKAGE", "\"$id\"")
}
