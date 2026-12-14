/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 接入公共契约与对应平台依赖。
 */
plugins {
    id("dusk.library")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android { androidResources.enable = true }
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-core"))
            api(project(":dusk-network"))
            api(project(":dusk-storage"))
            implementation(project(":dusk-notification"))
        }
        androidMain.dependencies {
            implementation(libs.androidx.core)
            api(libs.androidx.work)
        }
        commonTest.dependencies { implementation(libs.ktor.client.mock) }
    }
}
