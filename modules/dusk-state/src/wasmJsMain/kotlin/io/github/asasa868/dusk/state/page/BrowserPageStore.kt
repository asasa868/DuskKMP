package io.github.asasa868.dusk.state.page

private fun readValue(key: String): String? = js("sessionStorage.getItem(key)")
private fun writeValue(key: String, value: String): Unit = js("sessionStorage.setItem(key, value)")
private fun removeValue(key: String): Unit = js("sessionStorage.removeItem(key)")

/** 使用当前标签页的会话存储，刷新后可读，关闭标签后失效。 */
public class BrowserPageStore(private val prefix: String = "dusk.page.") : PageSnapshotStore {
    override fun read(key: String): PageSnapshot? {
        val value = readValue(prefix + key) ?: return null
        return PageSnapshot(value.substringBefore(':').toInt(), key, value.substringAfter(':'))
    }
    override fun write(snapshot: PageSnapshot) {
        writeValue(prefix + snapshot.pageKey, snapshot.schema.toString() + ":" + snapshot.payload)
    }
    override fun remove(key: String) { removeValue(prefix + key) }
}
