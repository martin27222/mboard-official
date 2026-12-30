// Kern der Zusatz-App „MBoard Sprechen“: Anbieter-Listen, Aufrufe, Rangfolge, Prompts.
// WHY eigenes JVM-Modul: Tests laufen in Sekunden ohne Android gegen einen lokalen HTTPS-Server (`./gradlew :mboard-voice-core:test`).
plugins {
    id("org.jetbrains.kotlin.jvm")
}

// WHY 17: gleiche Stufe wie :mboard-voice und :app
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // WHY: org.json gibt es nur auf Android; gleiche Version wie :app
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit")
    testImplementation("junit:junit:4.13.2")
}
