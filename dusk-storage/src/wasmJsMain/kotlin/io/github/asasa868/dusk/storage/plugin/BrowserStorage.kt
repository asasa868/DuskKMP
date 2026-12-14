/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:55"
 * @version 0.1.0-alpha01
 * @description 在对象仓事务完成后确认写入，保留配额与事务错误。
 */
package io.github.asasa868.dusk.storage.plugin

import io.github.asasa868.dusk.storage.keyvalue.Backend
import kotlin.coroutines.*
import kotlinx.serialization.json.Json

private fun transaction(name: String, value: String?, done: (String?) -> Unit, fail: (String) -> Unit): Unit = js("""
(() => {
    const request = indexedDB.open(name, 1);
    request.onupgradeneeded = () => request.result.createObjectStore('data');
    request.onerror = () => fail(request.error.name);
    request.onsuccess = () => {
        const db = request.result;
        try {
            const tx = db.transaction('data', value === null ? 'readonly' : 'readwrite');
            const store = tx.objectStore('data');
            const op = value === null ? store.get('v1') : store.put(value, 'v1');
            tx.oncomplete = () => done(op.result ?? null);
            tx.onabort = () => fail(tx.error?.name ?? 'abort');
        } catch (e) { fail(e.name); } finally { db.close(); }
    };
})()
""")

public fun browserStorage(namespace: String): StorageLocation {
    require(namespace.isNotBlank())
    return StorageLocation({ "dusk.$namespace.v1.$it" }) { name ->
        object : Backend {
            private var closed = false
            suspend fun run(value: String?): String? = suspendCoroutine { cont ->
                check(!closed)
                transaction(name, value, { cont.resume(it) }, { cont.resumeWithException(IllegalStateException(it)) })
            }
            override suspend fun load(): Map<String, String> = run(null)?.let { Json.decodeFromString<Map<String, String>>(it) }.orEmpty()
            override suspend fun save(values: Map<String, String>) { run(Json.encodeToString(values)) }
            override suspend fun close() { closed = true }
        }
    }
}
