/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 显式创建独立装配计划，按宿主授权激活可选能力。
 */
package io.github.asasa868.dusk.preset

import io.github.asasa868.dusk.auth.credential.DuskAuthConfig
import io.github.asasa868.dusk.auth.plugin.AuthPlugin
import io.github.asasa868.dusk.camera.config.DuskCameraConfig
import io.github.asasa868.dusk.camera.plugin.CameraPlugin
import io.github.asasa868.dusk.core.plugin.InitStage
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessPolicy
import io.github.asasa868.dusk.logging.Logging
import io.github.asasa868.dusk.logging.LoggingConfiguration
import io.github.asasa868.dusk.logging.Telemetry
import io.github.asasa868.dusk.logging.TelemetryConfiguration
import io.github.asasa868.dusk.logging.crash.CrashOptions
import io.github.asasa868.dusk.logging.crash.CrashPlugin
import io.github.asasa868.dusk.media.config.DuskMediaConfig
import io.github.asasa868.dusk.media.plugin.MediaPlugin
import io.github.asasa868.dusk.navigation.config.DuskNavigationConfig
import io.github.asasa868.dusk.navigation.plugin.NavigationPlugin
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration
import io.github.asasa868.dusk.push.plugin.PushConfig
import io.github.asasa868.dusk.push.plugin.PushPlugin
import io.github.asasa868.dusk.storage.plugin.StorageLocation
import io.github.asasa868.dusk.storage.plugin.StoragePlugin
import io.github.asasa868.dusk.telemetry.event.TelemetryConfig
import io.github.asasa868.dusk.telemetry.event.TelemetryPlugin
import io.github.asasa868.dusk.webview.core.WebViewConfig
import io.github.asasa868.dusk.webview.core.WebViewPlugin
import io.github.asasa868.dusk.work.plugin.WorkPlugin
import io.github.asasa868.dusk.work.runtime.WorkConfig

/** 缺少宿主地址、仓库或授权的能力留空。传入空值可单独裁剪默认服务。 */
public class FullOptions(
    public val logging: LoggingConfiguration? = LoggingConfiguration(),
    public val navigation: DuskNavigationConfig? = DuskNavigationConfig(),
    public val network: NetworkConfiguration? = null,
    public val storage: StorageLocation? = null,
    public val auth: DuskAuthConfig? = null,
    public val media: DuskMediaConfig? = DuskMediaConfig(),
    public val camera: DuskCameraConfig? = DuskCameraConfig(),
    public val webView: WebViewConfig? = null,
    public val work: WorkConfig? = null,
    public val telemetry: TelemetryConfiguration? = null,
    public val analytics: TelemetryConfig? = null,
    public val crash: CrashOptions? = null,
    public val push: PushConfig? = null,
)

/** 每次返回独立且可编辑的预设，宿主完成授权后再激活延迟批次。 */
public object FullPreset {
    public fun plan(options: FullOptions = FullOptions()): PluginPlan = PluginPlan().apply {
        options.logging?.let { preset(Logging, it) }
        options.navigation?.let { preset(NavigationPlugin, it) }
        options.network?.let { preset(Network, it) }
        options.storage?.let { preset(StoragePlugin, it) }
        options.auth?.let {
            preset(AuthPlugin, it)
            stage(AuthPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
        options.media?.let {
            preset(MediaPlugin, it)
            stage(MediaPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
        options.camera?.let {
            preset(CameraPlugin, it)
            stage(CameraPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
        options.webView?.let {
            preset(WebViewPlugin, it)
            stage(WebViewPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
        options.work?.let {
            preset(WorkPlugin, it)
            stage(WorkPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
        options.telemetry?.let {
            preset(Telemetry, it)
            stage(Telemetry.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
        options.analytics?.let {
            preset(TelemetryPlugin, it)
            stage(TelemetryPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
        options.crash?.let {
            preset(CrashPlugin, it)
            stage(CrashPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
        options.push?.let {
            preset(PushPlugin, it)
            stage(PushPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
    }
}
