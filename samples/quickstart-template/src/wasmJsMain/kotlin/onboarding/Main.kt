package onboarding

import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document

/** 浏览器页面拥有组合的生命周期。 */
fun main() {
    ComposeViewport(document.body!!) { App() }
}
