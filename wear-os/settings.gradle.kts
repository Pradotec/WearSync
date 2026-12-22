pluginManagement {
    repositories {
        google()
        // Google's mirror of Maven Central, which refuses shared CI runners when they are too many.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        // Google's mirror of Maven Central, which refuses shared CI runners when they are too many.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}
rootProject.name = "wearsync-wear-os"
include(":protocol", ":ancs", ":media", ":messages", ":bluetooth", ":health", ":app")
