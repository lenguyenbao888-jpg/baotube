plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

base {
    archivesName.set("BiEmTube")
}

android {
    namespace = "com.baotube.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.baotube.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        release {
            // Thu nhỏ APK: R8 rút gọn mã, bỏ tài nguyên không dùng. Không đụng tới chất lượng hình/âm thanh
            // (video và âm thanh do YouTube phát nguyên bản, app không nén lại).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Ký bằng khóa debug để APK cài được ngay. Muốn phát hành thật thì thay bằng khóa riêng của bạn.
            signingConfig = signingConfigs.getByName("debug")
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
    // addDocumentStartJavaScript: chèn script chặn quảng cáo trước khi trang YouTube chạy
    implementation("androidx.webkit:webkit:1.11.0")
}
