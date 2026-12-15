/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:38"
 * @version 0.1.0-alpha01
 * @description 显式测试入口，在真实窗口中核对布局、生命周期、授权与首帧。
 */
package io.github.asasa868.dusk.samples.compose

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.*
import io.github.asasa868.dusk.compose.activity.*
import io.github.asasa868.dusk.compose.media.*
import io.github.asasa868.dusk.compose.overlay.*
import io.github.asasa868.dusk.compose.screen.DuskScreenHost
import io.github.asasa868.dusk.compose.theme.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.navigation.host.*
import io.github.asasa868.dusk.navigation.route.DuskRoute
import io.github.asasa868.dusk.telemetry.compose.*
import io.github.asasa868.dusk.telemetry.event.*
import io.github.asasa868.dusk.telemetry.jank.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** 宿主测试显式调用，数据只在内存断言。 */
@Composable public fun HostJourney(android: Boolean = false, output: (String) -> Unit) {
    val appearance = remember { Appearance() }
    val nav = rememberDuskNavController(DuskRoute.Home)
    var mounted by remember { mutableStateOf(true) }
    var analytics by remember { mutableStateOf<io.github.asasa868.dusk.telemetry.DuskTelemetry?>(null) }
    val events = remember { mutableListOf<String>() }
    val panes = remember { mutableSetOf<String>() }
    val effects = remember { MutableSharedFlow<Int>() }
    var version by remember { mutableIntStateOf(1) }
    var callback by remember { mutableIntStateOf(0) }
    val pages = remember { mutableListOf<String>() }
    var dark by remember { mutableStateOf(false) }
    var rtl by remember { mutableStateOf(false) }
    var exited by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(output)
    DuskAppHost(analytics != null) {
        val feedback = LocalFeedback.current
        DuskAppTheme(appearance) {
            val direction = LocalLayoutDirection.current
            val background = MaterialTheme.colorScheme.background
            SideEffect { rtl = direction == LayoutDirection.Rtl; dark = background.luminance() < 0.5f }
            CompositionLocalProvider(LocalAnalytics provides analytics) {
                MonitorFrames(checkNotNull(analytics))
                Box(Modifier.fillMaxSize()) {
                    DuskNavHost(nav) { entry ->
                        DisposableEffect(entry.id) {
                            panes.add(entry.route.key)
                            onDispose { panes.remove(entry.route.key) }
                        }
                        Text(entry.route.key)
                    }
                    if (mounted) {
                        val current = version
                        DisposableEffect(Unit) { onDispose { exited = true } }
                        DuskScreenHost(remember { MutableStateFlow(0) }, effects, { callback = current + it }, "page", pages::add) {
                            Text("可见", Modifier.size(60.dp).duskExposure("probe"))
                        }
                    }
                    val launcher = DuskPhotoPicker.rememberLauncher(1, MediaType.IMAGE) { result ->
                        check(result.isEmpty())
                        latest("cancel")
                    }
                    Button(launcher::launch, Modifier.align(androidx.compose.ui.Alignment.Center)) { Text("选图取消") }
                    LaunchedEffect(feedback) {
                        withTimeout(10000) {
                            while (feedback.toast("直接提示") !is Outcome.Value) delay(150)
                        }
                        check(feedback.toast("直接提示") is Outcome.Value)
                        OverlayController(feedback).snackbar("降级提示")
                        feedback.toastEnabled = false
                        check(feedback.toast("关闭") is Outcome.Unsupported)
                        latest("fallback")
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        val runtime = Dusk.create { install(TelemetryPlugin, TelemetryConfig(listOf(AnalyticsSink { events.add(it.name) }))) }
        try {
            val service = runtime.service(TelemetryPlugin.key)
            service.activate()
            analytics = service
            suspend fun until(block: () -> Boolean) = withTimeout(20000) { while (!block()) delay(25) }
            until { pages.isNotEmpty() && effects.subscriptionCount.value > 0 }
            appearance.setThemeMode(ThemeMode.DARK)
            appearance.setAppLocales(listOf("ar", "en"))
            version = 2
            until { rtl && dark }
            effects.emit(3)
            until { callback == 5 }
            appearance.setThemeMode(ThemeMode.LIGHT)
            appearance.setLocale(null)
            until { !rtl && !dark }
            check(pages == listOf("page"))
            latest("theme rtl light callback")
            check(nav.navigateAndAwait(DuskRoute.Page("detail")))
            until { "detail" in panes }
            delay(700)
            latest("panes=" + panes.sorted().joinToString(","))
            if (!android) {
                until { panes.size == 2 }
                latest("wide")
                until { panes == setOf("detail") }
                latest("narrow")
            }
            check(nav.pop())
            until { panes == setOf("home") }
            check(events.isEmpty())
            service.setConsent(true)
            delay(180)
            service.setConsent(false)
            delay(550)
            check("dusk.exposure" !in events)
            service.setConsent(true)
            until { "dusk.exposure" in events && events.any { it.endsWith(".fully_drawn") } }
            mounted = false
            until { exited && effects.subscriptionCount.value == 0 }
            service.setConsent(false)
            val before = events.size
            delay(600)
            check(events.size == before && events.count { it == "dusk.exposure" } == 1 && events.count { it.endsWith(".fully_drawn") } == 1)
            latest("privacy exposure dispose first=1")
            latest("complete")
            awaitCancellation()
        } catch (error: CancellationException) {
            if (error is TimeoutCancellationException) latest("timeout " + panes + " " + events.take(5) + " " + pages)
            throw error
        } finally { withContext(NonCancellable) { runtime.close() } }
    }
}
