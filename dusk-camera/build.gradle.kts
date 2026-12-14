/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 按运行平台选取采集与编码依赖。
 */
plugins {
    id("dusk.library")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    android { androidResources.enable = true }
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-core"))
            api(libs.compose.foundation)
            implementation(libs.compose.lifecycle)
        }
        androidMain.dependencies {
            api(libs.androidx.activityCompose)
            implementation("androidx.concurrent:concurrent-futures-ktx:1.2.0")
            implementation(libs.camera.camera2)
            implementation(libs.camera.lifecycle)
            implementation(libs.camera.view)
            implementation(libs.camera.video)
        }
        jvmMain.dependencies {
            implementation(libs.kotlinx.coroutines.swing)
            val os = System.getProperty("os.name").lowercase()
            val arch = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x86_64"
            val platform = when {
                os.startsWith("mac") -> "macosx"
                os.startsWith("win") -> "windows"
                else -> "linux"
            } + "-$arch"
            implementation("org.bytedeco:javacv:${libs.versions.bytedeco.get()}") { isTransitive = false }
            for (artifact in listOf("javacpp:1.5.11", "ffmpeg:7.1-1.5.11", "opencv:4.10.0-1.5.11", "openblas:0.3.28-1.5.11")) {
                implementation("org.bytedeco:$artifact")
                runtimeOnly("org.bytedeco:$artifact:$platform")
            }
        }
    }
}
