plugins {
    id("com.android.application")
}

android {
    namespace = "com.fahril.btmouse"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.fahril.btmouse"
        minSdk = 28
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }

    signingConfigs {
        create("stable") {
            val ks = rootProject.file("keystore/mousebt.jks")
            if (ks.exists()) {
                storeFile = ks
                storePassword = "mousebt123"
                keyAlias = "mousebt"
                keyPassword = "mousebt123"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val stable = signingConfigs.findByName("stable")
            if (stable?.storeFile != null) {
                signingConfig = stable
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
