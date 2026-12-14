/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:28"
 * @version 0.1.0-alpha01
 * @description 重定向后从首个守卫重新审核。
 */
package io.github.asasa868.dusk.navigation.guard

import io.github.asasa868.dusk.navigation.route.DuskRoute
import kotlinx.coroutines.CancellationException

/** 每个守卫只决定当前目标的去向。 */
public fun interface DuskNavGuard {
    /** 拦截失败将终止本次导航，协程取消原样传播。 */
    public suspend fun intercept(route: DuskRoute): Decision
}

/** 守卫的三种处理结果。 */
public sealed interface Decision {
    public data object Allow : Decision
    public data object Cancel : Decision
    public data class Redirect(public val route: DuskRoute) : Decision
}

/** 事件不携带原始地址、参数和异常内容。 */
public enum class DuskNavEvent { GUARD_FAILED, REDIRECT_LIMIT, NOT_ATTACHED }

internal class GuardChain(guards: List<DuskNavGuard>, private val limit: Int) {
    private val chain = guards.toList()
    init { require(limit in 0..64) }
    suspend fun resolve(initial: DuskRoute, emit: (DuskNavEvent) -> Unit): DuskRoute? {
        var route = initial
        var redirects = 0
        retry@ while (true) {
            for (guard in chain) {
                val decision = try { guard.intercept(route) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { emit(DuskNavEvent.GUARD_FAILED); return null }
                when (decision) {
                    Decision.Allow -> Unit
                    Decision.Cancel -> return null
                    is Decision.Redirect -> {
                        if (redirects++ >= limit) { emit(DuskNavEvent.REDIRECT_LIMIT); return null }
                        route = decision.route
                        continue@retry
                    }
                }
            }
            return route
        }
    }
}
