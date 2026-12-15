/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 推送运行时服务，关闭时停用共享客户端并取消通道订阅。
 */
package io.github.asasa868.dusk.push.plugin

import io.github.asasa868.dusk.core.DuskService
import io.github.asasa868.dusk.push.DuskPush
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** 延迟推送插件交付的运行时资源；重复关闭保持幂等且不销毁排队工厂。 */
public class PushRuntime internal constructor() : DuskService() {
    private var closed = false

    /** 停用共享客户端并取消其通道订阅任务，不触发额外注册。 */
    override suspend fun close() {
        if (closed) return
        closed = true
        withContext(NonCancellable) {
            DuskPush.shared.deactivate()
        }
    }
}
