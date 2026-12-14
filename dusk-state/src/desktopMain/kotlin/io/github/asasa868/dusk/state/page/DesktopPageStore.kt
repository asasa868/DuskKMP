package io.github.asasa868.dusk.state.page

import java.util.prefs.Preferences

/** 宿主选择独立的偏好节点，适合小型页面快照。 */
public class DesktopPageStore(private val node: Preferences) : PageSnapshotStore {
    override fun read(key: String): PageSnapshot? {
        val value = node.get(key, null) ?: return null
        return PageSnapshot(value.substringBefore(':').toInt(), key, value.substringAfter(':'))
    }
    override fun write(snapshot: PageSnapshot) {
        node.put(snapshot.pageKey, snapshot.schema.toString() + ":" + snapshot.payload)
        node.flush()
    }
    override fun remove(key: String) { node.remove(key); node.flush() }
}
