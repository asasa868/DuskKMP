package io.github.asasa868.dusk.state.platform

import io.github.asasa868.dusk.state.page.*
import platform.Foundation.NSUserDefaults

/** 仅操作宿主给定的偏好域。 */
public class IosPageStore(private val defaults: NSUserDefaults) : PageSnapshotStore {
    override fun read(key: String): PageSnapshot? {
        val value = defaults.stringForKey("dusk.page.$key") ?: return null
        return PageSnapshot(value.substringBefore(':').toInt(), key, value.substringAfter(':'))
    }
    override fun write(snapshot: PageSnapshot) {
        defaults.setObject(snapshot.schema.toString() + ":" + snapshot.payload, forKey = "dusk.page." + snapshot.pageKey)
    }
    override fun remove(key: String) { defaults.removeObjectForKey("dusk.page.$key") }
}
