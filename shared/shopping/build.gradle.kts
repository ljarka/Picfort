plugins {
    id("picfort.kmp.library")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "com.github.ljarka.picfort.shared.shopping"
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":core:server"))
            api(libs.androidx.lifecycle.viewmodel)
            api(libs.kotlinx.datetime)

            implementation(project(":core:ui"))
            implementation(libs.compose.mp.runtime)
            implementation(libs.compose.mp.foundation)
            implementation(libs.compose.mp.ui)
            implementation(libs.compose.mp.material3)
            implementation(libs.compose.mp.material.icons.core)
            implementation(libs.kotlin.serialization.json)
            implementation(libs.coil)
        }
        androidMain.dependencies {
            implementation(project.dependencies.platform(libs.androidx.compose.bom))
        }
        iosMain.dependencies {
            implementation(libs.androidx.lifecycle.runtime.compose)
            implementation(libs.compose.mp.ui.backhandler)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
