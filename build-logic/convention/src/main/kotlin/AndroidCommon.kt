import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension

internal const val COMPILE_SDK = 36
internal const val MIN_SDK = 34
internal const val JVM_TOOLCHAIN = 21

/** Settings shared by every Android module (application and library). */
internal fun Project.configureAndroidCommon(extension: CommonExtension) {
    extension.apply {
        compileSdk = COMPILE_SDK
        defaultConfig.minSdk = MIN_SDK
    }
    configureKotlinToolchain()
    dependencies {
        add("testImplementation", libs.library("junit"))
        add("testImplementation", libs.library("kotlin-test-junit"))
    }
}

/** AGP's built-in Kotlin (or the kotlin-jvm plugin) honours the `kotlin` extension. */
internal fun Project.configureKotlinToolchain() {
    extensions.configure<KotlinBaseExtension> {
        jvmToolchain(JVM_TOOLCHAIN)
    }
}
