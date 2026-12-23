plugins {
    id("pewceps.android.library")
    id("pewceps.android.room")
    id("pewceps.hilt")
}

android {
    namespace = "me.chinmaysingh.pewceps.core.profile"

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(project(":core:common"))
    implementation(project(":core:sync"))
    api(libs.kotlinx.coroutines.core)
}
