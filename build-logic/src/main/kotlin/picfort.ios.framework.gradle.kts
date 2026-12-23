/** The framework of the iPhone app (ADR 0028). No Android target, so Android builds and CI never compile it. */
plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "PicfortKit"
            isStatic = true
        }
    }
}
