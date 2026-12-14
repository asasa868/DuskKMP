package io.github.asasa868.dusk.state

import io.github.asasa868.dusk.state.page.*
import androidx.lifecycle.SavedStateHandle
import kotlin.test.*

class PlatformSnapshotTest {
    @Test fun roundTripsVersionAndPayload() {
        val store = SavedPageStore(SavedStateHandle())
        try {
            val snapshot = PageSnapshot(2, "reader", "a:42")
            store.write(snapshot)
            assertEquals(snapshot, store.read("reader"))
            assertNull(store.read("another"))
            store.remove("reader")
            assertNull(store.read("reader"))
        } finally {
            store.remove("reader")
        }
    }
}
