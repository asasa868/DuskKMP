plugins {
    id("dusk.library")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    sourceSets {
        jvmTest { kotlin.srcDir("src/jvmAndAndroidTest/kotlin") }
        getByName("androidHostTest").kotlin.srcDir("src/jvmAndAndroidTest/kotlin")
        commonMain.dependencies {
            api(project(":dusk-core"))
            api(libs.ktor.client.core)
            api(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            api(libs.retrofit)
        }
        findByName("iosMain")?.dependencies { implementation(libs.ktor.client.darwin) }
        jvmMain.dependencies { implementation(libs.ktor.client.cio) }
        wasmJsMain.dependencies { implementation(libs.ktor.client.js) }
        commonTest.dependencies { implementation(libs.ktor.client.mock) }
    }
}
