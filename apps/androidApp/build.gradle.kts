plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "io.github.asasa868.dusk.samples.android"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "io.github.asasa868.dusk.samples.android"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += "release"
        }
    }
}

dependencies {
    add("benchmarkImplementation", "androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation(project(":composeApp"))
    implementation(project(":dusk-state"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:${libs.versions.compose.multiplatform.get()}")
    debugImplementation(project(":dusk-debug"))
    androidTestImplementation(project(":dusk-debug"))
    androidTestImplementation(project(":dusk-testing"))
    debugImplementation(project(":dusk-session"))
    debugImplementation(project(":dusk-navigation"))
    debugImplementation(project(":dusk-auth"))
    debugImplementation(libs.androidx.credentials.provider)
    androidTestAnnotationProcessor(libs.androidx.room.compiler)
    androidTestImplementation("androidx.test:runner:1.7.0")
}
