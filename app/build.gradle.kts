plugins {
    id("com.android.application")
}

android {
    namespace = "app.fp6launcher"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    defaultConfig {
        applicationId = "app.fp6launcher"
        minSdk = 33
        targetSdk = 37
        versionCode = 115
        versionName = "2.5"
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.5.0")
}
