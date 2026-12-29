plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.chaquopy)
}

android {
    namespace = "com.attendance.tool"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.attendance.tool"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.4.4"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

chaquopy {
    defaultConfig {
        version = "3.11"
        pip {
            install("openpyxl>=3.1,<4")
            install("chinese-calendar>=1.11,<2")
        }
    }
}
