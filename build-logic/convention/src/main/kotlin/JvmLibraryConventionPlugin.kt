import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/** Pure Kotlin/JVM module: no Android, fast tests. */
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        configureKotlinToolchain()
        dependencies {
            add("testImplementation", libs.library("junit"))
            add("testImplementation", libs.library("kotlin-test-junit"))
        }
    }
}
