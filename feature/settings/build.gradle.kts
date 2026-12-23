plugins {
    id("pewceps.android.library")
    id("pewceps.android.compose")
    id("pewceps.hilt")
}

// Type-safe navigation routes are @Serializable. The plugin comes from build-logic's classpath.
apply(plugin = "org.jetbrains.kotlin.plugin.serialization")

android {
    namespace = "me.chinmaysingh.pewceps.feature.settings"

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(project(":core:common"))
    implementation(project(":core:profile"))
    implementation(project(":core:sync"))
    implementation(project(":core:ui"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
