package io.github.asasa868.dusk.samples.compose

import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document

public fun main() {
    ComposeViewport(document.body!!) { App() }
}
