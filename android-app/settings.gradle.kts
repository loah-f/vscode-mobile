pluginManagement {
    repositories {
        google()
        // Google-hosted mirror reduces transient Maven Central rate-limit failures in CI.
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Keep the mirror ahead of Maven Central as a resilient fallback.
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2")
        }
        mavenCentral()
    }
}

rootProject.name = "VSCodeMobileAndroid"
include(":app", ":installer-core", ":installer-android")

project(":installer-core").projectDir = file("../android-runtime/installer-core")
project(":installer-android").projectDir = file("../android-runtime/installer-android")
