plugins {
    id("com.android.library")
}

dependencies {
    implementation(project(":camera-core"))
    testImplementation("junit:junit:4.13.2")
}

android {
    namespace = "dev.iris.render"
    compileSdk = 37
    defaultConfig {
        minSdk = 28
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
