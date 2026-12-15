/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 装配三端配方和独立的安卓注入示例。
 */
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
}

kotlin {
    android {
        namespace = "io.github.asasa868.dusk.recipes"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 24
        withHostTestBuilder {}.configure {}
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
    jvm { compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
    wasmJs {
        browser { testTask { useKarma { useChromeHeadless() } } }
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-core"))
            api(project(":dusk-logging"))
            api(project(":dusk-push"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
        // 桌面和网页共用宿主注入入口，安卓入口由独立应用生成。
        for (platform in listOf("jvm", "wasmJs")) {
            getByName(platform + "Main").kotlin.srcDir("src/hostMain/kotlin")
            getByName(platform + "Test").kotlin.srcDir("src/hostTest/kotlin")
        }
    }
}

tasks.named("check") {
    dependsOn("testAndroidHostTest", "jvmTest", "wasmJsBrowserTest")
    dependsOn(":samples:recipes:hilt-demo:assembleDebug", ":samples:recipes:hilt-demo:testDebugUnitTest")
}
