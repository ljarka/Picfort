plugins {
    id("picfort.android.library")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.paparazzi)
}

android {
    namespace = "com.github.ljarka.picfort.feature.school"

    buildFeatures {
        compose = true
    }
}

dependencies {
    api(project(":shared:school"))

    implementation(project(":core:model"))
    implementation(project(":core:network"))

    ksp(libs.hilt.android.compiler)

    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlin.serialization.json)

    testImplementation(project(":core:ui"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
