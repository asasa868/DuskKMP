plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "io.github.asasa868.dusk.samples.compose"
        compileSdk {
            version = release(37) {
                minorApiLevel = 2
            }
        }
        minSdk = 24
        withHostTestBuilder {}.configure {}
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }
    }

    jvm()
    if (providers.gradleProperty("dusk.enableIos").map(String::toBoolean).getOrElse(false)) {
        listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
            target.binaries.framework {
                baseName = "ComposeApp"
                isStatic = true
            }
        }
    }
    wasmJs {
        browser { testTask { useKarma { useChromeHeadless() } } }
        binaries.executable()
    }

    sourceSets {
        getByName("wasmJsMain").kotlin.srcDir(rootProject.file("samples/benchmark/src/shared/kotlin"))
        // 仅显式选用调试宿主时编入面板，默认分发与安卓公共代码没有调试依赖。
        val debugHost = providers.gradleProperty("dusk.debugHost").orNull == "true"
        for (target in listOf("jvmMain", "wasmJsMain")) {
            getByName(target).apply {
                kotlin.srcDir(if (debugHost) "src/debugHost/kotlin" else "src/standardHost/kotlin")
                if (debugHost) dependencies { implementation(project(":dusk-debug")) }
            }
        }
        commonMain.dependencies {
            implementation(project(":dusk-state"))
            implementation(project(":dusk-storage"))
            api(project(":dusk-navigation"))
            api(project(":dusk-auth"))
            api(project(":dusk-compose"))
            api(project(":dusk-media"))
            api(project(":dusk-camera"))
            api(project(":dusk-work"))
            api(project(":dusk-update"))
            api(project(":dusk-notification"))
            api(project(":dusk-share"))
            api(project(":dusk-webview"))
            api(project(":dusk-push"))
            api(project(":dusk-telemetry"))
            api(project(":dusk-logging"))
            api(project(":dusk-network"))
            api("org.jetbrains.compose.runtime:runtime:1.13.0")
            api("org.jetbrains.compose.foundation:foundation:1.13.0")
            api("org.jetbrains.compose.material3:material3:1.13.0")
            api("org.jetbrains.compose.ui:ui:1.13.0")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
