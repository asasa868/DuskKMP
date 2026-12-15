import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.publish.PublishingExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("maven-publish")
}

val libraries = extensions.getByType<VersionCatalogsExtension>().named("libs")

kotlin {
    explicitApi()
    android {
        namespace = "io.github.asasa868." + project.name.replace('-', '.')
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 24
        withHostTestBuilder {}.configure {}
        compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
    }
    jvm { compilerOptions.jvmTarget.set(JvmTarget.JVM_11) }
    wasmJs {
        browser { testTask { useKarma { useChromeHeadless() } } }
        binaries.library()
        if (project.name in setOf("dusk-navigation", "dusk-compose", "dusk-telemetry", "dusk-media", "dusk-camera", "dusk-notification", "dusk-share", "dusk-work", "dusk-update", "dusk-webview", "dusk-push", "dusk-debug", "dusk-testing", "dusk-preset")) {
            binaries.executable()
        }
    }
    if (providers.gradleProperty("dusk.enableIos").map(String::toBoolean).getOrElse(false)) {
        iosArm64()
        iosSimulatorArm64()
    }
    @OptIn(ExperimentalAbiValidation::class)
    abiValidation()
    sourceSets {
        if (project.name in setOf("dusk-core", "dusk-state", "dusk-logging", "dusk-network", "dusk-storage", "dusk-session", "dusk-navigation", "dusk-auth", "dusk-compose", "dusk-telemetry", "dusk-media", "dusk-camera", "dusk-notification", "dusk-share", "dusk-work", "dusk-update", "dusk-webview", "dusk-push", "dusk-testing", "dusk-debug")) {
            getByName("jvmMain").kotlin.srcDir("src/desktopMain/kotlin")
            for (name in listOf("jvmMain", "androidMain")) {
                getByName(name).kotlin.srcDir("src/jvmAndAndroidMain/kotlin")
            }
            project.extensions.extraProperties["duskDesktopSource"] = getByName("jvmMain").kotlin.srcDirs
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libraries.findLibrary("kotlinx-coroutines-test").get())
        }
        getByName("androidHostTest").dependencies {
            implementation(kotlin("test"))
            implementation(libraries.findLibrary("kotlinx-coroutines-test").get())
        }
    }
}

extensions.configure<PublishingExtension> {
    repositories.maven {
        name = "isolatedTest"
        url = uri(providers.gradleProperty("duskTestRepository").getOrElse(layout.buildDirectory.dir("test-maven").get().asFile.absolutePath))
    }
}
