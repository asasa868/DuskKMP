package onboarding

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application

/** 桌面宿主拥有窗口与组合的生命周期。 */
fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "DuskQuickstart") { App() }
}
