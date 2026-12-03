package io.github.asasa868.dusk.samples.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import io.github.asasa868.dusk.samples.compose.App

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "DuskKMP") {
        MaterialTheme { App() }
    }
}
