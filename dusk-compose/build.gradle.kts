plugins {
    id("dusk.library")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-state"))
            api(project(":dusk-core"))
            api(libs.compose.foundation)
            api(libs.compose.material)
            api(libs.compose.lifecycle)
        }
        jvmMain.dependencies { implementation(libs.kotlinx.coroutines.swing) }
        androidMain.dependencies {
            api(libs.androidx.activityCompose)
        }
    }
}
