plugins {
    id("com.android.application")
}

android {
    namespace = "dev.husoelrey.stickyreminders"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.husoelrey.stickyreminders"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
