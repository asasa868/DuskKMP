plugins { id("dusk.library") }

kotlin {
    sourceSets {
        getByName("androidMain").dependencies { api(libs.androidx.savedstate) }
        commonMain.dependencies { api(project(":dusk-core")) }
    }
}
