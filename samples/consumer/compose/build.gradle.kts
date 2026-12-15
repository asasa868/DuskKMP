plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    application
}
kotlin { jvmToolchain(21) }
dependencies {
    implementation("io.github.asasa868:dusk-starter:" + providers.gradleProperty("duskCandidateVersion").get())
    implementation("org.jetbrains.compose.runtime:runtime:" + libs.versions.compose.multiplatform.get())
}
application { mainClass.set("consumer.ComposeConsumerKt") }
