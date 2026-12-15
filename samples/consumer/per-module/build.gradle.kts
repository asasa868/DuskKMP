plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    application
}

kotlin {
    jvmToolchain(21)
}
dependencies {
    implementation("io.github.asasa868:dusk-core:" + providers.gradleProperty("duskCandidateVersion").get())
    implementation("io.github.asasa868:dusk-state:" + providers.gradleProperty("duskCandidateVersion").get())
    implementation("io.github.asasa868:dusk-logging:" + providers.gradleProperty("duskCandidateVersion").get())
    implementation("io.github.asasa868:dusk-network:" + providers.gradleProperty("duskCandidateVersion").get())
}
application { mainClass.set("consumer.PerModuleKt") }

tasks.register("checkDependencies") {
    doLast {
        val resolved = configurations.runtimeClasspath.get().incoming.resolutionResult.allComponents.mapNotNull { it.moduleVersion }
        val selected = resolved.filter { it.group == "io.github.asasa868" }.map { it.name }.toSet()
        check(selected.containsAll(setOf("dusk-core", "dusk-state", "dusk-logging", "dusk-network"))) { "per-module 阶段：基础模块缺失：$selected" }
        check("dusk-starter" !in selected && selected.none { it.contains("compose") }) { "per-module 阶段：出现 starter 或 Compose 传递依赖：$selected" }
        println("PER_MODULE_DEPENDENCIES_OK")
    }
}
