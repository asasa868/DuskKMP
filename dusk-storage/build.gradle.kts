/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:39"
 * @version 0.1.0-alpha01
 * @description 配置各平台持久化引擎与认证加密依赖。
 */
plugins { id("dusk.library") }

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-core"))
            api(project(":dusk-state"))
            api(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.androidx.preferences)
            api(libs.androidx.room)
            implementation(libs.tink.android)
        }
        jvmMain.dependencies {
            implementation(libs.sqlite.jdbc)
            implementation(libs.tink.desktop)
        }
    }
}
