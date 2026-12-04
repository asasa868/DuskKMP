plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    application
}
kotlin { jvmToolchain(21) }
dependencies {
    implementation("io.github.asasa868:dusk-starter:0.1.0-alpha01")
    implementation("org.jetbrains.compose.runtime:runtime:1.13.0")
}
application { mainClass.set("consumer.ComposeConsumerKt") }
