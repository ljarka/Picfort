/**
 * A library shared by Android and iOS (ADR 0028). Hilt, KSP and Paparazzi stay out of these modules:
 * the Android modules that use them do the wiring and the screenshots.
 */
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("com.android.lint")
}

kotlin {
    android {
        compileSdk {
            version = release(37) {
                minorApiLevel = 2
            }
        }
        minSdk = 26
        withHostTest { }
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }
    }
    iosArm64()
    iosSimulatorArm64()
}

// These modules have no debug and release variants, so `./gradlew testDebugUnitTest lintDebug`
// would skip them without an error. The same names keep them in the checks and CI.
tasks.register("testDebugUnitTest") {
    group = "verification"
    dependsOn("testAndroidHostTest")
}
tasks.register("lintDebug") {
    group = "verification"
    dependsOn("lintAndroidMain")
}
