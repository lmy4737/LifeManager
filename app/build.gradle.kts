plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.lifemanager.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.lifemanager.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "0.5.3"
    }

    buildTypes {
        release {
            // 个人离线应用：release 沿用本机 debug keystore 签名，生成可直接安装、可覆盖升级的包。
            // 仍不开启 R8/资源压缩（避免未在真机验证的 release-only 反射/裁剪问题）；以后正式上架前再换自己的发布 keystore 并评估混淆。
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    // 页面切换动画（版本由 Compose BOM 统一管理）
    implementation("androidx.compose.animation:animation")
    // Markdown 渲染（文档模块用；经典稳定版 4.6.2，不依赖 WebView）
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    implementation("io.noties.markwon:ext-strikethrough:4.6.2")
    implementation("io.noties.markwon:ext-tasklist:4.6.2")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // 本地 JVM 测试（Robolectric，无需真机/模拟器即可跑 Compose 启动与页面跳转测试）
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}