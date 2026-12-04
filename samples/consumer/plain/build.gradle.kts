plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    application
}

kotlin { jvmToolchain(21) }
dependencies {
    implementation("io.github.asasa868:dusk-starter:" + providers.gradleProperty("duskCandidateVersion").getOrElse("0.1.0-alpha01"))
    testImplementation(kotlin("test"))
}
application { mainClass.set("consumer.PlainKt") }

tasks.register("checkDependencies") {
    doLast {
        val resolved = configurations.runtimeClasspath.get().incoming.resolutionResult.allComponents.mapNotNull { it.moduleVersion }
        check(resolved.none { it.group.contains("compose") || it.group.contains("room") || it.group.contains("sqldelight") })
        check(resolved.any { it.group == "io.ktor" })
        check(gradle.includedBuilds.isEmpty())
        println("PLAIN_DEPENDENCIES_OK")
    }
}
