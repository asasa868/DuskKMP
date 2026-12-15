/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:10"
 * @version 0.1.0-alpha01
 * @description 调试面板、网络观察与本地数据自省依赖；仅调试宿主链接。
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
            api(project(":dusk-network"))
            api(project(":dusk-storage"))
            api(project(":dusk-state"))
            api(project(":dusk-compose"))
            implementation(project(":dusk-logging"))
            api(libs.compose.foundation)
            api(libs.compose.material)
            api(libs.compose.lifecycle)
        }
        androidMain.dependencies {
            api(libs.androidx.room)
        }
        commonTest.dependencies {
            implementation(libs.ktor.client.mock)
        }
    }
}
