plugins {
    id("pewceps.android.library")
    id("pewceps.android.compose")
    id("pewceps.android.room")
    id("pewceps.hilt")
}

// Type-safe navigation routes are @Serializable. The plugin comes from build-logic's classpath.
apply(plugin = "org.jetbrains.kotlin.plugin.serialization")

android {
    namespace = "me.chinmaysingh.pewceps.feature.body"

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(project(":core:common"))
    implementation(project(":core:sync"))
    implementation(project(":core:profile"))
    implementation(project(":core:ui"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
