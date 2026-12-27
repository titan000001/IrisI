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
        versionCode = 1
        versionName = "1.0"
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
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.collection:collection-ktx:1.4.4")
    implementation("androidx.compose.runtime:runtime:1.7.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
}
