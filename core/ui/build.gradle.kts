plugins {
    id("pewceps.android.library")
    id("pewceps.android.compose")
}

android {
    namespace = "me.chinmaysingh.pewceps.core.ui"

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
