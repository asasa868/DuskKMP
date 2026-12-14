/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 仅在更新就绪且用户同意后请求重载。
 */
package io.github.asasa868.dusk.update.install

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.update.source.*

private fun reload(): Unit = js("location.reload()")
public class BrowserUpdateHost(private val updater: DuskUpdater, private val consent: suspend () -> Boolean) : UpdateHost {
    override suspend fun apply(info: DuskUpdateInfo): Outcome<UpdateState> = when (val result = updater.download(info)) {
        is Outcome.Failure -> result
        is Outcome.Unsupported -> if (result.capability == "update.refresh") Outcome.Value(UpdateState.REFRESH_REQUIRED) else result
        is Outcome.Value -> if (!consent()) Outcome.Value(UpdateState.READY) else {
            reload()
            Outcome.Value(UpdateState.RELOAD_REQUESTED)
        }
    }
}
