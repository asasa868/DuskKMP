package io.github.asasa868.dusk.logging.file

import io.github.asasa868.dusk.core.file.FileRef
import kotlinx.coroutines.flow.*

private fun appendRecord(name: String, day: String, oldest: String, line: String, done: (String?) -> Unit): Unit = js("""
(() => {
    let db, finished = false;
    function finish(code) { if (!finished) { finished = true; db?.close(); done(code); } }
    try {
        const open = indexedDB.open('dusk.logs.' + name, 1);
        open.onupgradeneeded = () => open.result.createObjectStore('records', {autoIncrement:true}).createIndex('day','day');
        open.onerror = () => finish('log_open_failed');
        open.onblocked = () => finish('log_blocked');
        open.onsuccess = () => {
            db = open.result;
            if (finished) { db.close(); return; }
            try {
                const tx = db.transaction('records','readwrite');
                tx.onabort = () => finish(tx.error?.name === 'QuotaExceededError' ? 'log_quota_exceeded' : 'log_write_failed');
                tx.oncomplete = () => finish(null);
                const store = tx.objectStore('records');
                store.add({day,line});
                const cursor = store.index('day').openCursor(IDBKeyRange.upperBound(oldest,true));
                cursor.onsuccess = () => { const item = cursor.result; if (item) { item.delete(); item.continue(); } };
            } catch (_) { finish('log_write_failed'); }
        };
    } catch (_) { finish('log_open_failed'); }
})()
""")
internal actual fun dailyWriter(directory: FileRef, failed: (String) -> Unit): DailyWriter = object : DailyWriter {
    private val pending = MutableStateFlow(0)
    private var closed = false
    override fun append(day: String, oldest: String, line: String) {
        check(!closed)
        val name = directory.requireHandle() as String
        pending.value++
        appendRecord(name, day, oldest, line) { failure ->
            if (failure != null) failed(failure)
            pending.value--
        }
    }
    override suspend fun close() { closed = true; pending.first { it == 0 } }
}
