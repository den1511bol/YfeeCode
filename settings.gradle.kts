// YfeeCode — developer: @yfeeeee
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") // Termux terminal-view
    }
}
rootProject.name = "YfeeCode"
include(":app")
// Experimental pygame prototype (Developer: @yfeeeee). Off by default: enable with -PyfeePygame=true
if (providers.gradleProperty("yfeePygame").orNull == "true") include(":pygame")
