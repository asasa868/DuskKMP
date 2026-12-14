/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:56"
 * @version 0.1.0-alpha01
 * @description 在数据库版本变更事务内按序执行对象仓迁移。
 */
package io.github.asasa868.dusk.storage.room

import kotlin.coroutines.*
import kotlin.js.JsAny

private fun connect(name: String, version: Int, step: (JsAny, Int) -> Boolean, done: (JsAny) -> Unit, fail: () -> Unit): Unit = js("""
(() => {
    const request = indexedDB.open(name,version);
    request.onupgradeneeded = e => {
        for (let i=e.oldVersion;i<version;i++) {
            if (!step(request.result,i)) { request.transaction.abort(); break; }
        }
    };
    request.onerror = fail;
    request.onsuccess = () => {
        const db = request.result;
        db.onversionchange = () => db.close();
        done(db);
    };
})()
""")
private fun disconnect(db: JsAny): Unit = js("db.close()")
public class IndexedHandle(public val database: JsAny) : DatabaseHandle {
    override suspend fun close() { disconnect(database) }
}
public fun indexedFactory(name: String, migrations: List<(JsAny) -> Unit>): DatabaseFactory {
    val steps = migrations.toList()
    require(name.isNotBlank() && steps.isNotEmpty())
    return DatabaseFactory {
        suspendCoroutine { cont ->
            connect(name, steps.size, { db, version -> runCatching { steps[version](db) }.isSuccess },
                { cont.resume(IndexedHandle(it)) }, { cont.resumeWithException(IllegalStateException("迁移失败")) })
        }
    }
}
