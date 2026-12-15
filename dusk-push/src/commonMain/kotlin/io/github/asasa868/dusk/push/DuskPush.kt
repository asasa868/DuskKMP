/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 推送模块进程级入口，提供共享客户端与平台宿主挂接。
 */
package io.github.asasa868.dusk.push

import io.github.asasa868.dusk.push.client.DuskPushClient
import io.github.asasa868.dusk.push.client.PushClient
import io.github.asasa868.dusk.push.platform.attachPlatformPushHost

/** 推送模块的公开门面；共享客户端在激活前也可用于排队工厂。 */
public object DuskPush {
    internal val shared: DuskPushClient by lazy { DuskPushClient() }

    /** 始终返回进程内共享客户端，激活前调用不会触发任何通道注册。 */
    public fun client(): PushClient = shared

    /** 转交平台宿主对象，Android 传入 Context 用于通知权限判断。 */
    public fun attachHost(host: Any?) {
        attachPlatformPushHost(host)
    }
}
