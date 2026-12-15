/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 仅在安卓示例应用启用注入插件与符号处理器。
 */
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "io.github.asasa868.dusk.recipes.di"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        applicationId = "io.github.asasa868.dusk.recipes.hiltdemo"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = project.version.toString()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// 处理器自带的元数据读取器只支持到 2.4，示例内对齐项目编译器版本。
val metadataVersion = libs.versions.kotlin.get()
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.jetbrains.kotlin" && requested.name == "kotlin-metadata-jvm") {
            useVersion(metadataVersion)
        }
    }
}

dependencies {
    implementation(project(":samples:recipes"))
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit4)
    androidTestImplementation(libs.junit4)
    androidTestImplementation("androidx.test:runner:1.7.0")
}
