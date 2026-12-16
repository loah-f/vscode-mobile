plugins {
    id("com.android.application")
}

android {
    namespace = "com.loahf.vscodemobile"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.loahf.vscodemobile"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
