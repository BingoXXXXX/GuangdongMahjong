plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.bingoxxxxx.gdmahjong"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.bingoxxxxx.gdmahjong"
        // minSdk 24：覆盖 HarmonyOS 4.2（APK 兼容底座约 API 31）及主流安卓机型
        minSdk = 24
        // targetSdk 37：目标客户端 Android 17；高 targetSdk  APK 在低版本系统（含鸿蒙4.2）可正常安装运行
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false
        }
        debug {
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
