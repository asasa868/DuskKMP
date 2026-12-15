/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 配置播放与图像编解码依赖。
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
            api(libs.okhttp)
            implementation("androidx.lifecycle:lifecycle-process:2.11.1")
            implementation(libs.exif)
            api(libs.media3.session)
            implementation(libs.media3.exoplayer.asProvider())
            implementation(libs.media3.exoplayer.hls)
            implementation(libs.media3.exoplayer.dash)
            implementation(libs.media3.datasource.okhttp)
            implementation(libs.media3.ui)
        }
        jvmMain.dependencies {
            implementation(libs.kotlinx.coroutines.swing)
            implementation(libs.vlcj)
            implementation(libs.metadata)
        }
        wasmJsMain.dependencies {
            npm("shaka-player", libs.versions.shaka.get())
            npm("exifr", libs.versions.exifr.get())
        }
    }
}
