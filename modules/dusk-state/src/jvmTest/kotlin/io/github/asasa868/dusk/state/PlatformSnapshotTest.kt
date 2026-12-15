package io.github.asasa868.dusk.state

import io.github.asasa868.dusk.state.page.*
import java.util.prefs.Preferences
import java.util.UUID
import kotlin.test.*

class PlatformSnapshotTest {
    @Test fun roundTripsVersionAndPayload() {
        val node = Preferences.userRoot().node("dusk-test-" + UUID.randomUUID())
        val store = DesktopPageStore(node)
        try {
            val snapshot = PageSnapshot(2, "reader", "a:42")
            store.write(snapshot)
            assertEquals(snapshot, store.read("reader"))
            assertNull(store.read("another"))
            store.remove("reader")
            assertNull(store.read("reader"))
        } finally {
            node.removeNode()
        }
    }
}
