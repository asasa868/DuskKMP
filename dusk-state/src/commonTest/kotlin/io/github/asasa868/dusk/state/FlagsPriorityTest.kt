package io.github.asasa868.dusk.state

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.state.flags.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class FlagsPriorityTest {
    @Test fun mergesLayersAndRetainsSnapshotOnWriteFailure() = runTest {
        var reject = false
        val store = object : FeatureFlagStore {
            override suspend fun read() = mapOf("key" to "cache", "local" to "true")
            override suspend fun write(values: Map<String, String>) { check(!reject) }
        }
        val flags = FeatureFlags({ mapOf("key" to if (reject) "bad" else "remote") }, store, mapOf("key" to "built")) { 42L }
        assertEquals("built", flags.string("key"))
        flags.load()
        assertEquals("cache", flags.string("key"))
        flags.override("key", "override")
        assertIs<Outcome.Value<Unit>>(flags.refresh())
        assertEquals("override", flags.values.value["key"])
        flags.override("key", null)
        assertEquals("remote", flags.string("key"))
        assertTrue(flags.boolean("local", false))
        assertEquals(42L, flags.lastRefreshMillis)
        reject = true
        assertIs<Outcome.Failure>(flags.refresh())
        assertEquals("remote", flags.string("key"))
    }
}
