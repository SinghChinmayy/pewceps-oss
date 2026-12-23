pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "pewceps"

include(":app")
include(":core:common")
include(":core:ui")
include(":core:photos")
include(":core:sync")
include(":core:profile")
include(":core:health")
include(":feature:body")
include(":feature:health")
include(":feature:photos")
include(":feature:settings")
include(":feature:skincare")
include(":feature:workouts")
include(":feature:meds")
