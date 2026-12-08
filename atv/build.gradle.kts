import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

// Android TV Remote v2 protocol in common Kotlin. The iOS app uses it today; Android can move to it later.
// macosArm64 is only here so the native code runs in tests without a simulator.
kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    iosArm64()
    iosSimulatorArm64()
    macosArm64()

    sourceSets {
        commonMain.dependencies {
            // The TV browser's wire format and auth, shared with the Android apps.
            api(project(":protocol"))
            // The version Compose Multiplatform 1.13.0 already brings into the iOS app.
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation("junit:junit:4.13.2")
        }
    }
}

// LiveTvCheck and BrowserLiveCheck read their settings from the environment; Gradle must not cache a run that skipped them.
tasks.named<Test>("jvmTest") {
    listOf("ATV_HOST", "ATV_CODE_FILE", "ATV_STATE_DIR", "BROWSER_HOST", "BROWSER_CODE_FILE", "BROWSER_STATE_DIR").forEach { name ->
        System.getenv(name)?.let { inputs.property(name, it) }
    }
}
