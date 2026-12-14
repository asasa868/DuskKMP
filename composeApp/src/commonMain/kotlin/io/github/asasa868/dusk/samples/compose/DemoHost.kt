/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:33"
 * @version 0.1.0-alpha01
 * @description 共享示例装配持久化偏好、页面、浮层和观测入口。
 */
package io.github.asasa868.dusk.samples.compose

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import io.github.asasa868.dusk.compose.activity.*
import io.github.asasa868.dusk.compose.media.*
import io.github.asasa868.dusk.compose.overlay.*
import io.github.asasa868.dusk.compose.screen.DuskScreenHost
import io.github.asasa868.dusk.compose.theme.*
import io.github.asasa868.dusk.navigation.host.*
import io.github.asasa868.dusk.navigation.route.DuskRoute
import io.github.asasa868.dusk.storage.plugin.*
import io.github.asasa868.dusk.telemetry.DuskTelemetry
import io.github.asasa868.dusk.telemetry.compose.*
import io.github.asasa868.dusk.telemetry.jank.MonitorFrames
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

@Composable internal expect fun appearanceStore(): StorageLocation

@Composable internal fun DemoHost(appearance: Appearance, analytics: DuskTelemetry, controller: DemoPresenter,
    content: @Composable (DemoState, @Composable () -> Unit) -> Unit,
) {
    val nav = rememberDuskNavController(DuskRoute.Home)
    val scope = rememberCoroutineScope()
    val body: @Composable () -> Unit = {
        DuskAppTheme(appearance) {
            CompositionLocalProvider(LocalAnalytics provides analytics) {
                MonitorFrames(analytics)
                val feedback = LocalFeedback.current
                val overlay = remember(feedback) { OverlayController(feedback) }
                DuskNavHost(nav) { entry ->
                    if (entry.route is DuskRoute.Page) {
                        Column {
                            Text("详情")
                            Button({ nav.pop() }) { Text("返回") }
                        }
                    } else DuskScreenHost(controller.state, emptyFlow<Unit>(), {}, entry.id,
                        { scope.launch { analytics.screen("home") } }) { state ->
                        content(state) {
                            Row {
                                Button({ nav.navigate(DuskRoute.Page("detail")) }) { Text("详情") }
                                val picker = DuskPhotoPicker.rememberLauncher(3, MediaType.IMAGE) { files ->
                                    overlay.snackbar(if (files.isEmpty()) "未选择" else "已选 " + files.size)
                                }
                                Button(picker::launch) { Text("选图") }
                                Button({ feedback.toast("系统提示") }) { Text("提示") }
                            }
                            Row {
                                Button({ appearance.setAppLocales(listOf("ar", "en")) }) { Text("العربية") }
                                Button({ appearance.setLocale("zh") }) { Text("中文") }
                                Button({ appearance.setLocale(null) }) { Text("系统语言") }
                            }
                            Row {
                                ThemeMode.entries.forEach { mode ->
                                    Button({ appearance.setThemeMode(mode) }) { Text(listOf("跟随系统", "浅色", "深色")[mode.ordinal]) }
                                }
                            }
                        }
                    }
                }
                DuskOverlayHost(overlay)
            }
        }
    }
    if (LocalDuskBridges.current == null) DuskAppHost(true, body) else body()
}
