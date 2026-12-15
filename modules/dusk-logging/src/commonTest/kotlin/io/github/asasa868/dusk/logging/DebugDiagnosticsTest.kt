package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.DuskDiagnostic
import io.github.asasa868.dusk.core.DuskPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DebugDiagnosticsTest {
    @Test
    fun disabledByDefaultStoresNoRecords() {
        val diagnostics = DebugDiagnostics()

        diagnostics.record(DuskDiagnostic("state", "loaded", DuskPhase.READY, "request-1"))

        assertEquals(false, diagnostics.enabled)
        assertEquals(128, diagnostics.capacity)
        assertEquals(emptyList(), diagnostics.snapshot())
    }

    @Test
    fun enabledBufferEvictsOldestAndSnapshotIsIndependent() {
        val diagnostics = DebugDiagnostics(enabled = true, capacity = 2)
        val first = DuskDiagnostic("state", "first", DuskPhase.CREATING, "request-1")
        val second = DuskDiagnostic("state", "second", DuskPhase.READY, "request-2")
        val third = DuskDiagnostic("state", "third", DuskPhase.CLOSED, "request-3")

        diagnostics.record(first)
        diagnostics.record(second)
        diagnostics.record(third)

        val snapshot = diagnostics.snapshot()
        assertEquals(listOf(second, third), snapshot)
        diagnostics.clear()
        assertEquals(listOf(second, third), snapshot)
        assertEquals(emptyList(), diagnostics.snapshot())
    }

    @Test
    fun capacityMustBePositive() {
        assertFailsWith<IllegalArgumentException> { DebugDiagnostics(capacity = 0) }
    }

    @Test
    fun concurrentRecordsKeepCapacityAndSnapshotsStayIndependent() = runTest {
        withContext(Dispatchers.Default) {
            val diagnostics = DebugDiagnostics(enabled = true, capacity = 16)
            (1..500).map { index ->
                async {
                    diagnostics.record(DuskDiagnostic("state", "code-$index", DuskPhase.READY, "request-$index"))
                    diagnostics.snapshot()
                }
            }.awaitAll().forEach { snapshot ->
                assertTrue(snapshot.size <= 16)
                assertEquals(snapshot.toSet().size, snapshot.size)
            }

            assertEquals(16, diagnostics.snapshot().size)
        }
    }
}
