plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vscodemobile.dev"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vscodemobile.dev"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.2.0-diagnostic"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {\n        jniLibs {\n            useLegacyPackaging = true\n        }\n    }\n\n    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":installer-core"))
    implementation(project(":installer-android"))
}
