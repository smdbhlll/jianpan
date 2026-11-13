import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val cloud115 = providers.gradleProperty("cloud115").orNull == "true"

val localSigning =
    Properties().apply {
        val file = rootProject.file("signing/release.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }

android {
    namespace = "dev.jianpan"
    compileSdk = 36
    defaultConfig {
        applicationId = if (cloud115) "dev.jianpan.cloud115" else "dev.jianpan"
        buildConfigField("boolean", "CLOUD115", cloud115.toString())
        manifestPlaceholders["appLabel"] = if (cloud115) "简盘115" else "简盘"
        manifestPlaceholders["shareHost"] = if (cloud115) "115.com" else "pan.baidu.com"
        manifestPlaceholders["legacyShareHost"] = if (cloud115) "115.com" else "yun.baidu.com"
        minSdk = 29
        targetSdk = 36
        versionCode = if (cloud115) 4 else 10
        versionName = if (cloud115) "0.1.3" else "0.6.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if (localSigning.isNotEmpty())
            create("personalRelease") {
                storeFile = rootProject.file(localSigning.getProperty("storeFile"))
                storePassword = localSigning.getProperty("storePassword")
                keyAlias = localSigning.getProperty("keyAlias")
                keyPassword = localSigning.getProperty("keyPassword")
            }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (localSigning.isNotEmpty())
                signingConfig = signingConfigs.getByName("personalRelease")
        }
    }
    val cloudManifest = if (cloud115) "src/cloud115/AndroidManifest.xml" else "src/baidu/AndroidManifest.xml"
    sourceSets.getByName("debug").manifest.srcFile(cloudManifest)
    sourceSets.getByName("release").manifest.srcFile(cloudManifest)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.media3:media3-exoplayer:1.10.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.10.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.10.1")
    implementation("androidx.media3:media3-ui:1.10.1")
    implementation("androidx.media3:media3-session:1.10.1")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.lz4:lz4-java:1.8.0")
    implementation("org.jsoup:jsoup:1.21.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}
