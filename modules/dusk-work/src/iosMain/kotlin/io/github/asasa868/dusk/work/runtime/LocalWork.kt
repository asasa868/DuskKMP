/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 宿主存活期使用协程调度，重启时从持久仓恢复。
 */
package io.github.asasa868.dusk.work.runtime

internal actual fun scheduler(host: Any?, run: suspend (String) -> Unit): Scheduler = LocalScheduler()
