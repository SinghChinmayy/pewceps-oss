plugins {
    id("pewceps.android.library")
    id("pewceps.android.compose")
    id("pewceps.android.room")
    id("pewceps.hilt")
}

// Type-safe navigation routes are @Serializable. The plugin comes from build-logic's classpath.
apply(plugin = "org.jetbrains.kotlin.plugin.serialization")

android {
    namespace = "me.chinmaysingh.pewceps.feature.skincare"

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(project(":core:common"))
    implementation(project(":core:photos"))
    implementation(project(":core:sync"))
    implementation(project(":core:ui"))
    // One-way edge: skincare reads photos through its public API only (thumbnails, route helpers).
    implementation(project(":feature:photos"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
