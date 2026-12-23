plugins {
    id("pewceps.android.library")
    id("pewceps.android.compose")
    id("pewceps.hilt")
}

android {
    namespace = "me.chinmaysingh.pewceps.core.common"

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)

    testImplementation(libs.kotlinx.coroutines.test)
}
