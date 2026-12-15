/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 按宿主配置装配生产插件。
 */
plugins {
    id("dusk.library")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    sourceSets.commonMain.dependencies {
        api(project(":dusk-starter"))
        api(project(":dusk-navigation"))
        api(project(":dusk-storage"))
        api(project(":dusk-network"))
        api(project(":dusk-logging"))
        api(project(":dusk-telemetry"))
        api(project(":dusk-auth"))
        api(project(":dusk-camera"))
        api(project(":dusk-media"))
        api(project(":dusk-webview"))
        api(project(":dusk-work"))
        api(project(":dusk-push"))
    }
}
