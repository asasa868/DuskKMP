/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:24"
 * @version 0.1.0-alpha01
 * @description 导航仅依赖核心与序列化，持久化仓由宿主注入。
 */
plugins {
    id("dusk.library")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-core"))
            api(libs.kotlinx.serialization.json)
        }
    }
}
