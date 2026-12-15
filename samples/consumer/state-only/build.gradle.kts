plugins { kotlin("jvm"); application }
kotlin { jvmToolchain(21) }
dependencies { implementation("io.github.asasa868:dusk-state:" + providers.gradleProperty("duskCandidateVersion").get()) }
application { mainClass.set("consumer.StateOnlyKt") }
tasks.register("checkDependencies") {
    doLast {
        val resolved = configurations.runtimeClasspath.get().incoming.resolutionResult.allComponents.mapNotNull { it.moduleVersion }
        check(resolved.none { it.group == "io.ktor" || it.group.contains("compose") })
        check(resolved.none { it.group == "io.github.asasa868" && it.name !in setOf("dusk-state", "dusk-state-jvm", "dusk-core", "dusk-core-jvm") })
        println("STATE_ONLY_NO_KTOR_OK")
    }
}
