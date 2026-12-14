/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:10"
 * @version 0.1.0-alpha01
 * @description 观测模块接入日志脱敏与平台帧采样。
 */
plugins {
    id("dusk.library")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-logging"))
            api(project(":dusk-compose"))
        }
        androidMain.dependencies { implementation(libs.androidx.metrics) }
    }
}
