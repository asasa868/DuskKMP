/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:24"
 * @version 0.1.0-alpha01
 * @description 认证按平台选择系统能力，服务提供方由宿主选装。
 */
plugins { id("dusk.library") }

kotlin {
    sourceSets {
        commonMain.dependencies { api(project(":dusk-core")) }
        androidMain.dependencies {
            implementation(libs.androidx.credentials.core)
            api(libs.androidx.biometric)
        }
    }
}
