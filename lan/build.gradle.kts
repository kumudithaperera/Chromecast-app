import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

// Local Wi-Fi control of home devices other than the TV (today: the Midea air conditioner), written once
// for both apps. jvm is what Android uses; macosArm64 is only here so the native code runs in tests.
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
            // The version Compose Multiplatform 1.13.0 already brings into the iOS app.
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
        }
        jvmTest.dependencies {
            implementation("junit:junit:4.13.2")
        }
    }
}

// AcLiveCheck reads its settings from the environment; Gradle must not cache a run that skipped it.
tasks.named<Test>("jvmTest") {
    listOf("AC_HOST", "AC_ID", "AC_TOKEN_FILE", "AC_KEY_FILE", "AC_CHANGE", "PRINTER_HOST").forEach { name ->
        System.getenv(name)?.let { inputs.property(name, it) }
    }
}

// PosixLiveCheck (the iPhone's socket code, run on the Mac) reads the same settings.
tasks.named<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeHostTest>("macosArm64Test") {
    listOf("AC_HOST", "AC_TOKEN_FILE", "AC_KEY_FILE").forEach { name ->
        System.getenv(name)?.let {
            inputs.property(name, it)
            environment(name, it)
        }
    }
}
