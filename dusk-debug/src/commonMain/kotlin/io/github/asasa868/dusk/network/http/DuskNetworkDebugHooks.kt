/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:25"
 * @version 0.1.0-alpha01
 * @description 启动期登记的网络观察工厂；客户端先于登记创建时标记迟装且不再捕获。
 */
package io.github.asasa868.dusk.network.http

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/** 宿主在构建网络配置前创建，并交给调试插件在启动阶段绑定。 */
public class DuskNetworkDebugHooks {
    private data class HookState(
        val clientCreated: Boolean = false,
        val interceptor: NetworkExchangeObserver? = null,
        val lateInstall: Boolean = false,
    )

    private val state = MutableStateFlow(HookState())

    /** 构建配置时不触发，创建客户端时才一次性决定是否安装观察插件。 */
    public val observerFactory: () -> NetworkObserver = {
        state.getAndUpdate { it.copy(clientCreated = true) }.interceptor ?: NetworkObserver.None
    }

    /** 客户端已经创建时拒绝补装，现有及后续客户端均不追加捕获。 */
    public val lateInstall: Boolean get() = state.value.lateInstall

    internal fun bind(interceptor: NetworkExchangeObserver): Boolean {
        val before = state.getAndUpdate { current ->
            when {
                current.interceptor != null -> current
                current.clientCreated -> current.copy(lateInstall = true)
                else -> current.copy(interceptor = interceptor)
            }
        }
        return before.interceptor == null && !before.clientCreated
    }

    internal fun release() {
        state.update { current -> current.copy(interceptor = null) }
    }
}
