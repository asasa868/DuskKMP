import java.io.File
import java.security.MessageDigest

plugins {
    kotlin("multiplatform") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
    id("com.android.kotlin.multiplatform.library") version "9.4.1"
    id("com.android.application") version "9.4.1" apply false
}
kotlin {
    android {
        namespace = "onboarding.shared"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 24
    }
    jvm("desktop")
    wasmJs {
        browser()
        binaries.executable()
    }
    jvmToolchain(21)
    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            if (providers.gradleProperty("duskPrepareDependencies").orNull == "true") {
                implementation("io.github.asasa868:dusk-starter:0.1.0-alpha01")
            }
            // 在这里添加框架依赖。
        }
        val desktopMain by getting {
            dependencies { implementation(compose.desktop.currentOs) }
        }
    }
}
extensions.configure<org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec> {
    download.set(false)
}
compose.desktop {
    application {
        mainClass = "onboarding.MainKt"
        jvmArgs += listOf("-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8")
    }
}

// 预备阶段显式解析实际运行类路径，不能以编译成功代替运行依赖齐备。
val quickstartManifest = layout.projectDirectory.file(".quickstart/dependencies.tsv")
fun desktopRuntimeFiles() = tasks.named<JavaExec>("run").get().classpath.files
    .filter { it.isFile }.sortedBy { it.absolutePath }
fun dependencyDigest(file: File) = MessageDigest.getInstance("SHA-256")
    .digest(file.readBytes()).joinToString("") { "%02x".format(it) }

tasks.register("prepareQuickstartDependencies") {
    dependsOn("desktopMainClasses", ":androidApp:assembleDebug",
        "kotlinWasmUpgradePackageLock", "wasmJsBrowserDevelopmentExecutableDistribution")
    doLast {
        check(providers.gradleProperty("duskPrepareDependencies").orNull == "true") {
            "预备必须指定 -PduskPrepareDependencies=true"
        }
        val files = desktopRuntimeFiles()
        check(files.any { it.name.startsWith("dusk-starter") }) { "缺少候选运行依赖" }
        quickstartManifest.asFile.apply {
            parentFile.mkdirs()
            writeText(files.joinToString("\n", postfix = "\n") {
                dependencyDigest(it) + "\t" + it.absolutePath
            })
        }
        println("预备完成：桌面运行依赖共 ${files.size} 项；清单：${quickstartManifest.asFile}")
    }
}
tasks.register("checkQuickstartDependencies") {
    doLast {
        check(gradle.startParameter.isOffline) { "完整性检查必须使用 --offline，避免检查时下载补齐" }
        check(providers.gradleProperty("duskPrepareDependencies").orNull == "true") {
            "完整性检查必须指定 -PduskPrepareDependencies=true"
        }
        check(quickstartManifest.asFile.isFile) { "缺少预备清单；请先完成 prepareQuickstartDependencies" }
        val expected = quickstartManifest.asFile.readLines().filter { it.isNotBlank() }.associate {
            val parts = it.split('\t', limit = 2)
            check(parts.size == 2) { "预备清单格式损坏" }
            parts[1] to parts[0]
        }
        val actual = desktopRuntimeFiles().associate { it.absolutePath to dependencyDigest(it) }
        check(expected.isNotEmpty() && actual == expected) { "运行依赖缺失、变化或损坏，请重新预备" }
        println("完整性检查通过：${actual.size} 项桌面运行依赖均存在且摘要一致")
    }
}
