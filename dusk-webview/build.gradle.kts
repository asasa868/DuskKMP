/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 网页容器契约与平台适配依赖，界面工具随公开签名导出。
 */
plugins {
    id("dusk.library")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-core"))
            api(libs.kotlinx.serialization.json)
            api(libs.compose.foundation)
            implementation(libs.compose.material)
        }
        androidMain.dependencies {
            implementation(libs.androidx.webkit)
            implementation(libs.androidx.browser)
        }
    }
}
