plugins {
    id("pewceps.android.library")
    id("pewceps.android.room")
    id("pewceps.hilt")
}

apply(plugin = "org.jetbrains.kotlin.plugin.serialization")

android {
    namespace = "me.chinmaysingh.pewceps.core.health"

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(project(":core:common"))
    api(project(":core:sync"))
    api(libs.androidx.health.connect)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
}
