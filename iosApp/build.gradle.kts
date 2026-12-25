// The Kotlin side of the iPhone app (ADR 0028): the framework that Picfort.xcodeproj builds and links.
plugins {
    id("picfort.ios.framework")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        iosMain.dependencies {
            implementation(project(":core:model"))
            implementation(project(":core:server"))
            implementation(project(":core:ui"))
            implementation(project(":shared:events"))
            implementation(project(":shared:family"))
            implementation(project(":shared:school"))
            implementation(project(":shared:setup"))
            implementation(project(":shared:shopping"))
            implementation(project(":shared:wall"))
            implementation(libs.compose.mp.runtime)
            implementation(libs.compose.mp.foundation)
            implementation(libs.compose.mp.ui)
            implementation(libs.compose.mp.material3)
            implementation(libs.kotlin.serialization.json)
            implementation(libs.androidx.lifecycle.runtime.compose)
            implementation(libs.coil)
            implementation(libs.coil.network.ktor3)
        }
        iosTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
    }
}
