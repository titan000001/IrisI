plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.iris.one"
    compileSdk = 37
    defaultConfig {
        minSdk = 28
        applicationId = "dev.iris.one"
        targetSdk = 37
        versionCode = 3
        versionName = "1.1.1-beta.1"
    }
    signingConfigs {
        val storePath = System.getenv("IRIS_KEYSTORE_PATH")
        val storePass = System.getenv("IRIS_KEYSTORE_PASSWORD")
        val alias = System.getenv("IRIS_KEY_ALIAS")
        val keyPass = System.getenv("IRIS_KEY_PASSWORD")
        if (!storePath.isNullOrBlank() && !storePass.isNullOrBlank() &&
            !alias.isNullOrBlank() && !keyPass.isNullOrBlank()) {
            create("release") {
                storeFile = file(storePath)
                storePassword = storePass
                keyAlias = alias
                keyPassword = keyPass
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }
    buildTypes {
        // A separate data sandbox lets device QA coexist with the installed signed beta.
        create("qa") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".qa"
            versionNameSuffix = "-qa"
            matchingFallbacks += "debug"
        }
        release {
            isDebuggable = false
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":camera-core"))
    implementation(project(":render-core"))
    implementation(project(":stab-core"))
    implementation(project(":ui-viewfinder"))
    implementation(platform("androidx.compose:compose-bom:2025.02.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.collection:collection-ktx:1.4.4")
    implementation("androidx.compose.runtime:runtime")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
}
