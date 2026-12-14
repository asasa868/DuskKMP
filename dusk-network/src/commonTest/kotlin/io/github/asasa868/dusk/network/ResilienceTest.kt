/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:48"
 * @version 0.1.0-alpha01
 * @description 断言探测互斥、来源校验和敏感头隔离。
 */
package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.network.failover.*
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlin.test.*

class ResilienceTest {
    private val plan = FailoverPlan(listOf("https://second.invalid/api"))
    private val config = ResilienceConfig(NetworkConfiguration("https://first.invalid"), plan)

    @Test fun oneHalfOpenProbe() = runNetworkTest {
        val circuit = Circuit(plan)
        circuit.finish(circuit.acquire(0)!!, 0, true)
        assertNull(circuit.acquire(59999))
        val probes = List(100) { async { circuit.acquire(60000) } }.awaitAll().filterNotNull()
        assertEquals(1, probes.size)
        circuit.finish(probes.single(), 60000, true)
        assertNull(circuit.acquire(89999))
        circuit.finish(circuit.acquire(90000)!!, 90000, false)
        repeat(3) { assertNotNull(circuit.acquire(90000)) }
    }

    @Test fun refuseUnsafeReplayAndFreezeHeaders() = runNetworkTest {
        assertFailsWith<IllegalArgumentException> {
            NetworkWithResilience.validate(config.copy(plan = plan.copy(backups = listOf("http://second.invalid"))))
        }
        for (safe in listOf(false, true)) {
            val seen = mutableListOf<HttpRequestData>()
            val client = HttpClient(MockEngine) { engine { addHandler {
                seen += it
                if (seen.size == 1) throw ConnectTimeoutException("超时")
                respond("ok")
            } } }
            installResilience(client, config.copy(plan = plan.copy(replayWrites = true), cookiesFor = { "host=" + it.host }))
            try {
                suspend fun post() = client.post("https://first.invalid/x%2Fy?p=a%2Bb&p=c") {
                    setBody("payload")
                    header("Authorization", "private")
                    header("X-Tag", "1"); header("X-Tag", "2")
                    if (safe) header("Idempotency-Key", "unique")
                }
                if (!safe) {
                    assertFailsWith<ConnectTimeoutException> { post() }
                    assertEquals(1, seen.size)
                } else {
                    post()
                    assertEquals(2, seen.size)
                    val last = seen.last()
                    assertEquals("https://second.invalid/api/x%2Fy?p=a%2Bb&p=c", last.url.toString())
                    assertEquals(listOf("1", "2"), last.headers.getAll("X-Tag"))
                    assertNull(last.headers["Authorization"])
                    assertEquals("host=second.invalid", last.headers["Cookie"])
                    assertEquals("no-store", last.headers["Cache-Control"])
                }
            } finally { client.close() }
        }
    }
}
