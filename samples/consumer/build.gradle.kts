plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.compose.compiler) apply false
}

plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsRootPlugin> {
    extensions.configure<org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec> {
        download.set(false)
    }
}

val profile = providers.gradleProperty("duskProfile").getOrElse("starter")
plugins.withType<org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnPlugin> {
    extensions.configure<org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootExtension> {
        lockFileDirectoryProperty.set(layout.projectDirectory.dir("kotlin-js-store/$profile"))
    }
}

val selected = when (profile) {
    "starter" -> listOf("starter")
    "small" -> listOf("state", "network")
    "full" -> listOf("starter-full")
    "state", "debug", "testing" -> listOf("state")
    else -> error("未知消费者 $profile")
}

subprojects {
    layout.buildDirectory.set(layout.projectDirectory.dir("build/$profile"))
    val version = providers.gradleProperty("duskCandidateVersion").get()
    extra["coordinates"] = selected.map { "io.github.asasa868:dusk-$it:$version" }
    extra["profile"] = profile
    if (name in setOf("mobile", "multiplatform")) {
        tasks.register("consumerGraph") {
            doLast {
                check(gradle.includedBuilds.isEmpty())
                val scopes = if (project.name == "mobile") {
                    listOf("debugRuntimeClasspath", "releaseRuntimeClasspath", "debugUnitTestRuntimeClasspath", "releaseUnitTestRuntimeClasspath")
                } else {
                    listOf("jvmRuntimeClasspath", "jvmTestRuntimeClasspath", "wasmJsRuntimeClasspath", "wasmJsTestRuntimeClasspath")
                }
                for (scope in scopes) {
                    val configuration = project.configurations.getByName(scope)
                    val graph = configuration.incoming.resolutionResult
                    check(graph.allDependencies.none { it is org.gradle.api.artifacts.result.UnresolvedDependencyResult }) { "未解析依赖 $scope" }
                    check(graph.allComponents.none {
                        val id = it.id
                        id is org.gradle.api.artifacts.component.ProjectComponentIdentifier && id.projectPath != project.path
                    }) { "消费者依赖图出现源码工程 $profile $scope" }
                    val modules = graph.allComponents.mapNotNull { it.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier }
                    val dusk = modules.filter { it.group == "io.github.asasa868" }
                    val names = dusk.map { it.module.removeSuffix("-jvm").removeSuffix("-android").removeSuffix("-wasm-js").removeSuffix("-wasmjs") }.toSet()
                    val state = setOf("dusk-core", "dusk-state")
                    val expected = when (profile) {
                        "starter" -> state + setOf("dusk-starter", "dusk-logging", "dusk-network")
                        "small" -> state + "dusk-network"
                        "full" -> setOf("core", "state", "logging", "network", "starter", "starter-full",
                            "compose", "storage", "session", "navigation", "auth", "telemetry", "media",
                            "camera", "notification", "share", "work", "update", "webview", "push", "preset").map { "dusk-$it" }.toSet()
                        "debug" -> if (project.name != "mobile" || scope.startsWith("debug")) {
                            state + setOf("dusk-debug", "dusk-network", "dusk-storage", "dusk-compose", "dusk-logging")
                        } else state
                        "testing" -> if (scope.contains("Test")) {
                            state + setOf("dusk-testing", "dusk-storage", "dusk-compose", "dusk-webview")
                        } else state
                        else -> state
                    }
                    check(names == expected) { "消费者模块边界错误 $profile $scope，预期 $expected，实际 $names" }
                    val candidate = providers.gradleProperty("duskCandidateVersion").get()
                    check(dusk.all { it.version == candidate }) { "消费者候选版本混用 $profile $scope" }
                    val extension = if (project.name == "mobile") "aar" else if (scope.startsWith("jvm")) "jar" else "klib"
                    val artifacts = configuration.incoming.artifactView {
                        componentFilter {
                            (it as? org.gradle.api.artifacts.component.ModuleComponentIdentifier)?.group == "io.github.asasa868"
                        }
                        if (project.name == "mobile") {
                            attributes.attribute(org.gradle.api.artifacts.type.ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "aar")
                        }
                    }.artifacts.artifacts
                    check(artifacts.isNotEmpty() && artifacts.all { it.file.isFile && it.file.length() > 0 }) { "候选制品缺失 $profile $scope" }
                    check(artifacts.all { it.file.extension == extension }) { "候选制品平台不符 $profile $scope" }
                    val artifactNames = artifacts.map {
                        (it.id.componentIdentifier as org.gradle.api.artifacts.component.ModuleComponentIdentifier).module
                            .removeSuffix("-jvm").removeSuffix("-android").removeSuffix("-wasm-js").removeSuffix("-wasmjs")
                    }.toSet()
                    check(artifactNames == expected) { "消费者实际制品不完整 $profile $scope，实际 $artifactNames" }
                    if (!scope.contains("Test")) {
                        check(modules.none { it.module.startsWith("kotlinx-coroutines-test") || it.module.startsWith("ktor-client-mock") ||
                            it.module.contains("fixture") || it.group.startsWith("junit") || it.group.startsWith("org.junit") ||
                            it.module.startsWith("hilt-") || it.module.startsWith("benchmark-") }) { "生产依赖混入测试或样例工具 $profile $scope" }
                    }
                    if (expected.none { it in setOf("dusk-compose", "dusk-debug", "dusk-testing") }) {
                        check(modules.none { it.group.contains("compose") || it.group.contains("room") || it.group.contains("sqldelight") }) { "未选择界面或数据库却引入相关依赖 $profile $scope" }
                    }
                    if (profile == "state" || (profile in setOf("debug", "testing") && expected == state)) {
                        check(modules.none { it.group == "io.ktor" || it.group == "com.squareup.okhttp3" || it.group == "com.squareup.retrofit2" }) { "纯状态变体出现网络依赖 $profile $scope" }
                    }
                    println("DUSK_GRAPH $scope " + modules.map { it.displayName }.sorted().joinToString(","))
                }
                println("DUSK_GRAPH_OK $profile ${project.name}")
            }
        }
    }
}

