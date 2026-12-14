/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:39"
 * @version 0.1.0-alpha01
 * @description 共享会话依赖网络与存储，安卓提供原生适配器。
 */
plugins {
    id("dusk.library")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-storage"))
            api(project(":dusk-network"))
        }
        androidMain.dependencies {
            api(libs.okhttp)
            implementation(libs.guava.domain)
        }
        jvmMain.dependencies { implementation(libs.guava.domain) }
    }
}
