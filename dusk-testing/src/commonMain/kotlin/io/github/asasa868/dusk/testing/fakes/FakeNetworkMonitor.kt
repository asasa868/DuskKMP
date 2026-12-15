/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:02"
 * @version 0.1.0-alpha01
 * @description 手动控制连接状态与链路类型的网络替身。
 */
package io.github.asasa868.dusk.testing.fakes

import io.github.asasa868.dusk.core.system.NetworkMonitor
import io.github.asasa868.dusk.core.system.NetworkType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 未启动时连接状态为空；setConnected 可随时切换并在启动后持续可见。 */
public class FakeNetworkMonitor : NetworkMonitor {
    private val connected = MutableStateFlow<Boolean?>(null)
    private val linkType = MutableStateFlow(NetworkType.UNKNOWN)
    private var started = false

    override val isConnected: StateFlow<Boolean?> = connected.asStateFlow()
    override val type: StateFlow<NetworkType> = linkType.asStateFlow()

    /** 模拟监听是否已启动。 */
    public val isStarted: Boolean get() = started

    override fun start() {
        if (started) return
        started = true
        if (connected.value == null) connected.value = true
        if (linkType.value == NetworkType.UNKNOWN) linkType.value = NetworkType.WIFI
    }

    override fun stop() {
        started = false
        connected.value = null
        linkType.value = NetworkType.UNKNOWN
    }

    /** 切换联网状态；断开时链路类型同步为 NONE，恢复默认使用 WIFI。 */
    public fun setConnected(value: Boolean) {
        connected.value = value
        linkType.value = if (value) {
            if (linkType.value == NetworkType.NONE || linkType.value == NetworkType.UNKNOWN) NetworkType.WIFI else linkType.value
        } else {
            NetworkType.NONE
        }
    }

    /** 设置链路类型；NONE 同时视为断开。 */
    public fun setType(type: NetworkType) {
        linkType.value = type
        connected.value = when (type) {
            NetworkType.NONE -> false
            NetworkType.UNKNOWN -> null
            else -> true
        }
    }

    /** 回到未启动初始态。 */
    public fun reset() { stop() }
}
