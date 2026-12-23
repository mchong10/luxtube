import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Optional personal signing key. Keep keystore.properties and the .jks out of git.
// Without them the release APK is signed with this machine's debug key.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.luxtube.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.luxtube.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 4
        versionName = "1.3"
        resourceConfigurations += "en"
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("personal") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("personal") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.media:media:1.7.0")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.window:window-java:1.4.0")
    testImplementation("junit:junit:4.13.2")
}
