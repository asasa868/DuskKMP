plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.compose.compiler) apply false
}

val profile = providers.gradleProperty("duskProfile").getOrElse("starter")
val selected = when (profile) {
    "starter" -> listOf("starter")
    "small" -> listOf("state", "network")
    "full" -> listOf("starter-full")
    "state", "debug", "testing" -> listOf("state")
    else -> error("未知消费者 $profile")
}

subprojects {
    val version = providers.gradleProperty("duskCandidateVersion").get()
    extra["coordinates"] = selected.map { "io.github.asasa868:dusk-$it:$version" }
    extra["profile"] = profile
    if (name in setOf("mobile", "multiplatform")) {
        tasks.register("consumerGraph") {
            doLast {
                check(gradle.includedBuilds.isEmpty())
                val scopes = if (project.name == "mobile") {
                    listOf("debugRuntimeClasspath", "releaseRuntimeClasspath", "debugUnitTestRuntimeClasspath")
                } else {
                    listOf("jvmRuntimeClasspath", "jvmTestRuntimeClasspath", "wasmJsRuntimeClasspath", "wasmJsTestRuntimeClasspath")
                }
                for (scope in scopes) {
                    val graph = project.configurations.getByName(scope).incoming.resolutionResult
                    check(graph.allDependencies.none { it is org.gradle.api.artifacts.result.UnresolvedDependencyResult }) { "未解析依赖 $scope" }
                    val modules = graph.allComponents.mapNotNull { it.id as? org.gradle.api.artifacts.component.ModuleComponentIdentifier }
                    println("DUSK_GRAPH $scope " + modules.map { it.displayName }.sorted().joinToString(","))
                }
            }
        }
    }
}

