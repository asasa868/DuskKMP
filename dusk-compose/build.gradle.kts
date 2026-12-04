plugins {
    id("dusk.library")
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-state"))
            api("org.jetbrains.compose.runtime:runtime:1.13.0")
        }
    }
}
