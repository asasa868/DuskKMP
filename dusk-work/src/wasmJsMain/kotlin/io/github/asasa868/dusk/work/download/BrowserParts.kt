/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 分块写入浏览器事务仓，校验后才生成文件授权。
 */
package io.github.asasa868.dusk.work.download

import io.github.asasa868.dusk.core.file.*
import kotlin.coroutines.*
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.Json

private fun transact(key: String, action: String, chunk: String?, done: (String, JsAny?) -> Unit, fail: () -> Unit): Unit = js("""
(() => {
    const open = indexedDB.open('dusk.download.parts',1);
    open.onupgradeneeded = () => open.result.createObjectStore('chunks');
    open.onerror = fail;
    open.onsuccess = () => {
        const db = open.result;
        const tx = db.transaction('chunks','readwrite');
        db.close();
        const store = tx.objectStore('chunks');
        const range = IDBKeyRange.bound([key,0],[key,Number.MAX_SAFE_INTEGER]);
        const size = store.get(key);
        let parts;
        size.onsuccess = () => {
            if (action === 'append') {
                const bytes = Uint8Array.from(atob(chunk), c=>c.charCodeAt(0));
                store.put(bytes,[key,size.result || 0]);
                store.put((size.result || 0)+bytes.length,key);
            } else if (action === 'clear') {
                store.delete(range);
                store.delete(key);
            } else if (action === 'digest' || action === 'deliver') parts = store.getAll(range);
        };
        tx.onabort = fail;
        tx.oncomplete = async () => {
            try {
                if (!parts) return done(String(size.result || 0),null);
                const blob = new Blob(parts.result);
                if (action === 'deliver') return done('',blob);
                const hash = await crypto.subtle.digest('SHA-256',await blob.arrayBuffer());
                done(Array.from(new Uint8Array(hash), b=>b.toString(16).padStart(2,'0')).join(''),null);
            } catch (_) { fail(); }
        };
    };
})()
""")
public class BrowserParts(private val access: BrowserFileAccess) : DownloadParts {
    private suspend fun run(req: DuskDownloadRequest, action: String, data: String? = null) = suspendCoroutine<Pair<String, JsAny?>> { c ->
        transact(Json.encodeToString(req), action, data, { value, blob -> c.resume(value to blob) },
            { c.resumeWithException(IllegalStateException("分片操作失败")) })
    }
    override suspend fun offset(req: DuskDownloadRequest): Long = run(req, "size").first.toLong()
    override suspend fun reset(req: DuskDownloadRequest) { run(req, "clear") }
    override suspend fun append(req: DuskDownloadRequest, bytes: ByteArray) { run(req, "append", Base64.encode(bytes)) }
    override suspend fun digest(req: DuskDownloadRequest): String = run(req, "digest").first
    override suspend fun deliver(req: DuskDownloadRequest): FileRef {
        val file = access.selected(checkNotNull(run(req, "deliver").second))
        reset(req)
        return file
    }
}
