/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 核对地址边界、到期删除、读盘失败和清除时的在途写入。
 */
package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class SessionTest {
    private val url = "https://a.example.com/app/login"

    @Test fun pathHostSecureAndExpiry() = runTest {
        var time = 1000L
        val disk = MemoryKeyValueStore()
        val jar = PersistentSession(disk) { time }
        try {
            jar.saveFromResponse(url, listOf(Cookie("sid", "one", secure = true, maxAge = 2),
                Cookie("bad", "foreign", domain = "other.com"), Cookie("bad", "suffix", domain = "com")))
            assertEquals("one", jar.loadForRequest(url).single().value)
            for (other in listOf("http://a.example.com/app", "https://a.example.com/application",
                "https://b.a.example.com/app", "https://a.example.com.evil.com/app")) assertTrue(jar.loadForRequest(other).isEmpty())
            time += 2000
            assertTrue(jar.loadForRequest(url).isEmpty())
            assertIs<Outcome.Value<Unit>>(jar.flush())
            assertNull(disk.get("cookies"))
        } finally { jar.close() }
    }

    @Test fun readFailurePreservesMemory() = runTest {
        val disk = MemoryKeyValueStore()
        val jar = PersistentSession(disk)
        try {
            jar.saveFromResponse(url, listOf(Cookie("sid", "one")))
            assertIs<Outcome.Value<Unit>>(jar.flush())
            disk.put("cookies", "broken")
            assertIs<Outcome.Failure>(jar.hydrate())
            assertEquals("one", jar.loadForRequest(url).single().value)
            jar.saveFromResponse(url, listOf(Cookie("sid", "gone", maxAge = 0)))
            assertTrue(jar.loadForRequest(url).isEmpty())
        } finally { jar.close() }
    }

    @Test fun clearWinsAgainstDelayedWrite() = runTest {
        val start = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val raw = MemoryKeyValueStore()
        val jar = PersistentSession(object : KeyValueStore by raw {
            override suspend fun put(key: String, value: String) {
                start.complete(Unit)
                release.await()
                raw.put(key, value)
            }
        })
        try {
            jar.saveFromResponse(url, listOf(Cookie("id", "old")))
            start.await()
            assertEquals("old", jar.loadForRequest(url).single().value)
            val clear = async(start = CoroutineStart.UNDISPATCHED) { jar.clear("example.com") }
            assertTrue(jar.loadForRequest(url).isEmpty())
            release.complete(Unit)
            assertIs<Outcome.Value<Unit>>(clear.await())
            assertIs<Outcome.Value<Unit>>(jar.hydrate())
            assertNull(raw.get("cookies"))
            assertTrue(jar.loadForRequest(url).isEmpty())
        } finally { release.complete(Unit); jar.close() }
    }
}
