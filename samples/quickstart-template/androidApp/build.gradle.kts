plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "onboarding.android"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        applicationId = "onboarding.android"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
}
dependencies {
    implementation(project(":"))
    implementation("androidx.activity:activity-compose:1.13.0")
}
