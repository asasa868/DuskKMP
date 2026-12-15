/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:10"
 * @version 0.1.0-alpha01
 * @description 测试基座依赖，复用核心、状态、存储、界面与网页容器契约。
 */
plugins {
    id("dusk.library")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-core"))
            api(project(":dusk-state"))
            api(project(":dusk-storage"))
            api(libs.kotlinx.coroutines.test)
            api(project(":dusk-compose"))
            implementation(project(":dusk-webview"))
        }
        androidMain.dependencies { api(libs.junit4) }
        jvmMain.dependencies { api(libs.junit4) }
        commonTest.dependencies {
            implementation(project(":dusk-network"))
            implementation(project(":dusk-logging"))
        }
    }
}
