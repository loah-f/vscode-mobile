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
    }
}

rootProject.name = "VSCodeMobileAndroid"
include(":app", ":installer-core", ":installer-android")

project(":installer-core").projectDir = file("../android-runtime/installer-core")
project(":installer-android").projectDir = file("../android-runtime/installer-android")
