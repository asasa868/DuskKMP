plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    application
}

kotlin {
    jvmToolchain(21)
    sourceSets.getByName("main").kotlin.srcDir("../plain/src/main/kotlin")
}
dependencies {
    implementation("io.github.asasa868:dusk-core:" + providers.gradleProperty("duskCandidateVersion").get())
    implementation("io.github.asasa868:dusk-state:" + providers.gradleProperty("duskCandidateVersion").get())
    implementation("io.github.asasa868:dusk-network:" + providers.gradleProperty("duskCandidateVersion").get())
}
application { mainClass.set("consumer.PlainKt") }

tasks.register("checkDependencies") {
    doLast {
        val resolved = configurations.runtimeClasspath.get().incoming.resolutionResult.allComponents.mapNotNull { it.moduleVersion }
        val selected = resolved.filter { it.group == "io.github.asasa868" }.map { it.name }.toSet()
        check(selected.containsAll(setOf("dusk-core", "dusk-state", "dusk-network"))) { "no-logging 阶段：基础模块缺失：$selected" }
        check("dusk-logging" !in selected && "dusk-starter" !in selected && selected.none { it.contains("compose") }) { "no-logging 阶段：解析了未选择模块：$selected" }
        println("NO_LOGGING_DEPENDENCIES_OK")
    }
}
