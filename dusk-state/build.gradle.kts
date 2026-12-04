plugins { id("dusk.library") }

kotlin {
    sourceSets {
        commonMain.dependencies { api(project(":dusk-core")) }
    }
}
