@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.asasa868.dusk.samples.compose

private fun browserOrigin(): String = js("window.location.origin")

internal actual fun defaultFixtureBaseUrl(): String = browserOrigin()
