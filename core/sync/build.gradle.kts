plugins {
    id("pewceps.android.library")
    id("pewceps.android.room")
    id("pewceps.hilt")
}

android {
    namespace = "me.chinmaysingh.pewceps.core.sync"

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(project(":core:common"))
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.kotlinx.coroutines.test)
}
