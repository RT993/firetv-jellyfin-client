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
        // LoadersPack-Android (the CurvesLoader) is only published here, not on Maven Central.
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "firetv-jellyfin-client"
include(":app")
