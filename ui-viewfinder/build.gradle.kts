plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.iris.viewfinder"
    compileSdk = 37
    defaultConfig {
        minSdk = 28
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":camera-core"))
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.runtime:runtime:1.7.1")
    implementation("androidx.collection:collection-ktx:1.4.4")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
}

val verifyViewfinderBoundary by tasks.registering {
    val sources = fileTree("src") { include("**/*.kt", "**/*.java") }
    inputs.files(sources)
    doLast {
        sources.forEach { source ->
            check(!source.readText().contains("android.hardware.camera2")) {
                "Camera2 belongs in :camera-core. Found in $source"
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(verifyViewfinderBoundary) }
