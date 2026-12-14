/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:57"
 * @version 0.1.0-alpha01
 * @description 真实浏览器对象仓升级与密文损坏，另注入配额异常验证回滚。
 */
package io.github.asasa868.dusk.storage

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.storage.crypto.*
import io.github.asasa868.dusk.storage.plugin.*
import io.github.asasa868.dusk.storage.room.*
import kotlinx.coroutines.test.runTest
import kotlin.js.JsAny
import kotlin.test.*

private fun add(db: JsAny, name: String): Unit = js("db.createObjectStore(name)")
private fun count(db: JsAny): Int = js("db.objectStoreNames.length")
private fun quota(): Unit = js("""
(() => {
    const proto = IDBObjectStore.prototype;
    const original = proto.put;
    proto.put = function() { proto.put = original; throw new DOMException('quota','QuotaExceededError'); };
})()
""")
class BrowserStorageTest {
    @Test fun browserEncryption() = runTest { persistence(browserStorage("test"), BrowserKeys("test")) }
    @Test fun migrationAndQuotaFailure() = runTest {
        val registry = DatabaseRegistry()
        registry.register("data", indexedFactory("m2.test", listOf({ add(it, "a") }, { add(it, "b") })))
        val handle = (registry.open("data") as Outcome.Value).value as IndexedHandle
        assertEquals(2, count(handle.database))
        registry.close()
        val runtime = StorageRuntime(browserStorage("quota"))
        val store = runtime.store("test")
        store.put("item", "ok")
        quota()
        assertEquals("QuotaExceededError", assertFails { store.put("item", "rejected") }.message)
        assertEquals("ok", store.get("item"))
        runtime.close()
    }
}
