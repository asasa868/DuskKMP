plugins { id("dusk.library") }

kotlin {
    sourceSets {
        commonMain.dependencies { api(libs.kotlinx.coroutines.core) }
    }
}
