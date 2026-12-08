@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package onboarding

private fun browserOrigin(): String = js("window.location.origin")

internal actual fun fixtureBaseUrl(): String = browserOrigin()
