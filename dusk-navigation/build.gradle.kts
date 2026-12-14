/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:24"
 * @version 0.1.0-alpha01
 * @description 导航界面适配多端布局，持久化仓由宿主注入。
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
        }
        androidMain.dependencies {
            implementation(libs.androidx.navdisplay)
            implementation(libs.androidx.adaptive)
        }
    }
}
