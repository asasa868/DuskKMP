/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:42"
 * @version 0.1.0-alpha01
 * @description 验证并发过期、递归刷新和退出竞争。
 */
package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.network.auth.*
import io.github.asasa868.dusk.network.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class RefreshTest {
    private val denied = HttpResult.ApiFailure("-1001", "过期")

    @Test fun refreshOnceForHundredCalls() = runTest {
        var count = 0
        lateinit var auth: DuskTokenAuthenticator
        auth = DuskTokenAuthenticator("old", { count++; yield(); assertEquals(denied, auth.execute { denied }); "new" })
        val results = List(100) { async { auth.execute { if (auth.token == "old") denied else HttpResult.Success(1) } } }.awaitAll()
        assertEquals(1, count)
        assertTrue(results.all { it == HttpResult.Success(1) })
    }

    @Test fun logoutAndCancellationInvalidateRefresh() = runTest {
        var notified = 0
        val auth = DuskTokenAuthenticator("old", { yield(); null }, { notified++ })
        List(20) { async { auth.execute { denied } } }.awaitAll()
        assertEquals(1, notified)
        for (logout in listOf(true, false)) {
            val ready = CompletableDeferred<Unit>()
            val pending = DuskTokenAuthenticator("old", { ready.complete(Unit); delay(10); "new" })
            val request = launch { pending.execute { denied } }
            ready.await()
            if (logout) pending.updateToken(null) else request.cancel()
            request.join()
            assertEquals(if (logout) null else "old", pending.token)
        }
    }
}
