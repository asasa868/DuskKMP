/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:31"
 * @version 0.1.0-alpha01
 * @description 覆盖缓存重启、防降级、非法配置和取消。
 */
package io.github.asasa868.dusk.navigation.config

import io.github.asasa868.dusk.core.MemoryKeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.*

class ConfigTest {
    private val home = RouteRule("home")
    private val builtin = RouteConfig(1, listOf(home))
    @Test fun cacheSurvivesDowngrade() = runTest {
        val store = MemoryKeyValueStore()
        var raw = Json.encodeToString(builtin.copy(version = 3))
        fun resolver() = DuskRouteConfigResolver(builtin, { raw }, store, 1)
        val fresh = resolver().refresh()
        assertEquals(RouteOrigin.REMOTE, fresh.origin)
        raw = Json.encodeToString(builtin)
        val old = resolver().refresh()
        assertEquals(RouteOrigin.CACHE, old.origin)
        assertEquals(3, old.config.version)
        assertEquals(fresh.updatedAtMillis, old.updatedAtMillis)
        assertEquals("version_rollback", old.error)
        raw = "{"
        store.put("dusk.routes.v1", "broken")
        val fallback = resolver().refresh()
        assertEquals(RouteOrigin.DEFAULT, fallback.origin)
        assertEquals("cache_invalid,remote_invalid", fallback.error)
    }
    @Test fun invalidRules() = runTest {
        val store = MemoryKeyValueStore()
        for (rules in listOf(listOf(home, home), listOf(home.copy(enabled = false)), listOf(home.copy(minAppVersion = 2)),
            listOf(home.copy(deepLinks = listOf("file://a"))), listOf(home.copy(h5Hosts = listOf("bad@host"))))) {
            val source = RouteConfigSource { Json.encodeToString(RouteConfig(2, rules)) }
            assertEquals("remote_invalid", DuskRouteConfigResolver(builtin, source, store, 1).refresh().error)
        }
        assertFailsWith<CancellationException> {
            DuskRouteConfigResolver(builtin, { throw CancellationException() }, store, 1).refresh()
        }
    }
}
