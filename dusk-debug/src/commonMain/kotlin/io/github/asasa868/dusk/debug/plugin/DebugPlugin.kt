/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:35"
 * @version 0.1.0-alpha01
 * @description 调试启动插件：先于网络客户端登记观察钩子，发布构建强制保持禁用。
 */
package io.github.asasa868.dusk.debug.plugin

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.util.nowMillis
import io.github.asasa868.dusk.debug.DuskDebug
import io.github.asasa868.dusk.debug.network.RecordBuffer
import io.github.asasa868.dusk.network.http.DuskNetworkDebugInterceptor

/** 调试插件服务，持有唯一门面并在关闭时撤销捕获。 */
public class DebugRuntime internal constructor(public val debug: DuskDebug) : DuskService() {
    override suspend fun close() { debug.detach() }
}

/** 调试启动插件；只在显式调试构建且启用时登记观察器。 */
public object DebugPlugin : DuskPlugin<DebugConfig, DebugRuntime> {
    override val key: ServiceKey<DebugRuntime> = ServiceKey("debug")

    override fun freeze(configuration: DebugConfig): DebugConfig =
        configuration.copy(allowedBaseUrls = configuration.allowedBaseUrls.toSet())

    override fun validate(configuration: DebugConfig) {
        require(configuration.recordCapacity in 1..10_000) { "记录容量必须在 1 到 10000 之间" }
        require(configuration.previewBytes in 1..65_536) { "预览字节必须在 1 到 65536 之间" }
        configuration.allowedBaseUrls.forEach { url ->
            require(DebugUrlPolicy.normalize(url) != null) { "调试许可地址无效" }
        }
    }

    override suspend fun create(context: DuskContext, configuration: DebugConfig): ResourceBinding<DebugRuntime> {
        val active = configuration.enabled && configuration.build == DebugBuild.DEBUG
        if (!active) {
            val core = DebugCore(false, DebugConfig(), null, null, lateInstall = false)
            return ResourceBinding(DebugRuntime(DuskDebug(core)))
        }
        val buffer = RecordBuffer(configuration.recordCapacity)
        val hooks = configuration.networkHooks
        val now = { context.environment.nowMillis() }
        var core: DebugCore? = null
        val interceptor = DuskNetworkDebugInterceptor(
            buffer = buffer,
            previewBytes = configuration.previewBytes,
            captureActive = { core?.let { it.captureActive.value && !it.closed.value } == true },
            nowMillis = now,
        )
        val bound = hooks?.let { it.bind(interceptor) } ?: false
        val late = hooks?.lateInstall == true
        val created = DebugCore(true, configuration, buffer, hooks?.takeIf { bound }, late)
        core = created
        created.captureActive.value = bound
        return ResourceBinding(DebugRuntime(DuskDebug(created)))
    }
}
