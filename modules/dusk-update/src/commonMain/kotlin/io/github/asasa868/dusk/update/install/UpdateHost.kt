/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 区分等待用户确认、刷新提示和重载请求。
 */
package io.github.asasa868.dusk.update.install

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.update.source.*

public enum class UpdateState { USER_CONFIRMATION, REFRESH_REQUIRED, READY, RELOAD_REQUESTED }
public fun interface UpdateHost { public suspend fun apply(info: DuskUpdateInfo): Outcome<UpdateState> }
internal inline fun <T,R> Outcome<T>.then(next: (T) -> Outcome<R>): Outcome<R> = when (this) {
    is Outcome.Value -> next(value)
    is Outcome.Unsupported -> this
    is Outcome.Failure -> this
}
