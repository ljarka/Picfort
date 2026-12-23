// The Kotlin side of the iPhone app (ADR 0028): the framework that Picfort.xcodeproj builds and links.
plugins {
    id("picfort.ios.framework")
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    sourceSets {
        iosMain.dependencies {
            implementation(project(":core:model"))
            implementation(project(":core:server"))
            implementation(project(":core:ui"))
            implementation(project(":shared:school"))
            implementation(libs.compose.mp.runtime)
            implementation(libs.compose.mp.foundation)
            implementation(libs.compose.mp.ui)
            implementation(libs.compose.mp.material3)
            implementation(libs.kotlin.serialization.json)
        }
        iosTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
    }
}
