import java.util.Properties

plugins {
    id("pewceps.android.application")
    id("pewceps.android.compose")
    id("pewceps.hilt")
}

// Type-safe navigation routes are @Serializable. The plugin comes from build-logic's classpath.
apply(plugin = "org.jetbrains.kotlin.plugin.serialization")

/** versionCode = number of commits on HEAD; 1 when git is missing or this is not a git checkout. */
val gitCommitCount: Int = runCatching {
    providers.exec {
        commandLine("git", "rev-list", "--count", "HEAD")
        workingDir = rootDir
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().toInt()
}.getOrDefault(1)

/** Optional release signing: keystore.properties at the repo root (git-ignored). */
val keystoreProperties: Properties? = rootProject.file("keystore.properties")
    .takeIf { it.isFile }
    ?.let { file -> Properties().apply { file.inputStream().use { load(it) } } }

android {
    namespace = "me.chinmaysingh.pewceps"

    defaultConfig {
        applicationId = "me.chinmaysingh.pewceps"
        versionCode = gitCommitCount
        versionName = "0.0.1"
    }

    signingConfigs {
        if (keystoreProperties != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Dev loop: installs next to the release app (own package, own data, debug key), so a
        // watcher can reinstall on every save without touching the release signature or data.
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (keystoreProperties != null) {
                signingConfigs.getByName("release")
            } else {
                logger.warn("WARNING: keystore.properties not found, signing release with the debug key.")
                signingConfigs.getByName("debug")
            }
        }
    }
}

dependencies {
    implementation(project(":core:ui"))
    implementation(project(":core:profile"))
    implementation(project(":core:sync"))
    implementation(project(":core:health"))
    implementation(project(":feature:body"))
    implementation(project(":feature:health"))
    implementation(project(":feature:photos"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:skincare"))
    implementation(project(":feature:workouts"))
    implementation(project(":feature:meds"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
}
