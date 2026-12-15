/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 仅导出生产能力，调试与测试工具由消费者单独选择。
 */
plugins { id("dusk.library") }

kotlin {
    sourceSets.commonMain.dependencies {
        api(project(":dusk-starter"))
        api(project(":dusk-compose"))
        api(project(":dusk-storage"))
        api(project(":dusk-session"))
        api(project(":dusk-navigation"))
        api(project(":dusk-auth"))
        api(project(":dusk-telemetry"))
        api(project(":dusk-media"))
        api(project(":dusk-camera"))
        api(project(":dusk-notification"))
        api(project(":dusk-share"))
        api(project(":dusk-work"))
        api(project(":dusk-update"))
        api(project(":dusk-webview"))
        api(project(":dusk-push"))
        api(project(":dusk-preset"))
    }
}
