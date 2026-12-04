plugins { id("dusk.library") }

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":dusk-core"))
            api(project(":dusk-state"))
            api(project(":dusk-logging"))
            api(project(":dusk-network"))
        }
    }
}
