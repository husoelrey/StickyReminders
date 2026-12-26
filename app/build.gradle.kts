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
        versionCode = 4
        versionName = "1.3"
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
