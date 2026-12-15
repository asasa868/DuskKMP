/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 隔离安卓宏基准、启动配置生成和存储对照依赖。
 */
plugins { id("com.android.test") }

android {
    namespace = "io.github.asasa868.dusk.benchmark"
    compileSdk = 37
    compileSdkMinor = 2
    targetProjectPath = ":androidApp"
    experimentalProperties["android.experimental.self-instrumenting"] = true
    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        create("benchmark") {
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    sourceSets.getByName("main").kotlin.srcDir("src/shared/kotlin")
}

androidComponents {
    beforeVariants(selector().all()) { it.enable = it.buildType == "benchmark" }
}

dependencies {
    implementation(project(":dusk-storage"))
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
    implementation("androidx.test:runner:1.7.0")
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.test.uiautomator:uiautomator:2.4.1")
    implementation("com.tencent:mmkv:2.4.3")
}
