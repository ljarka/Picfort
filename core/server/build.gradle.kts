plugins {
    id("picfort.kmp.library")
}

kotlin {
    android {
        namespace = "com.github.ljarka.picfort.core.server"
    }

    sourceSets {
        // Android calls the server with OkHttp, from :core:network.
        iosMain.dependencies {
            api(libs.ktor.client.core)
            implementation(libs.ktor.client.darwin)
            implementation(libs.kotlin.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        iosTest.dependencies {
            implementation(libs.ktor.client.mock)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
