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
import kotlinx.serialization.json.*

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
private fun objectStoreNames(db: JsAny): String = js("JSON.stringify(Array.from(db.objectStoreNames))")
private fun readStore(db: JsAny, name: String, limit: Int, done: (String) -> Unit, fail: (String) -> Unit): Unit = js("""
(() => {
  try {
    const tx = db.transaction(name, 'readonly');
    const req = tx.objectStore(name).getAll(null, limit);
    req.onerror = () => fail(req.error ? req.error.name : 'read_error');
    req.onsuccess = () => {
      const records = req.result || [];
      const columns = [];
      const seen = new Set();
      for (const rec of records) {
        if (rec && typeof rec === 'object' && !ArrayBuffer.isView(rec) && !(rec instanceof ArrayBuffer)) {
          for (const k of Object.keys(rec)) if (!seen.has(k)) { seen.add(k); columns.push(k); }
        }
      }
      const binary = new Set();
      const cell = async (v) => {
        if (v === null || v === undefined) return [null, false];
        if (v instanceof ArrayBuffer) return ['<binary:' + v.byteLength + ' bytes>', true];
        if (ArrayBuffer.isView(v)) return ['<binary:' + v.byteLength + ' bytes>', true];
        if (typeof Blob !== 'undefined' && v instanceof Blob) return ['<binary:' + v.size + ' bytes>', true];
        if (typeof v === 'object') return [JSON.stringify(v), false];
        return [String(v), false];
      };
      Promise.all(records.map(async rec => {
        const values = [];
        for (const col of columns) {
          const pair = await cell(rec ? rec[col] : null);
          if (pair[1]) binary.add(col);
          values.push(pair[0]);
        }
        return values;
      })).then(rows => {
        done(JSON.stringify({columns, rows, binary: Array.from(binary)}));
      }).catch(e => fail(e && e.name ? e.name : 'read_error'));
    };
  } catch (e) { fail(e && e.name ? e.name : 'read_error'); }
})()
""")

public class IndexedHandle(public val database: JsAny) : DatabaseHandle {
    override val kind: String get() = "object_store"
    override fun tables(): List<String> = Json.decodeFromString(objectStoreNames(database))
    override suspend fun rows(table: String, limit: Int): DatabaseTable? {
        if (table !in tables()) return null
        val count = limit.coerceIn(0, 500)
        val raw = suspendCoroutine<String> { continuation ->
            readStore(database, table, count,
                { continuation.resume(it) },
                { continuation.resumeWithException(IllegalStateException(it)) })
        }
        val root = Json.parseToJsonElement(raw).jsonObject
        val columns = root.getValue("columns").jsonArray.map { it.jsonPrimitive.content }
        val rows = root.getValue("rows").jsonArray.map { row ->
            row.jsonArray.map { cell -> cell.jsonPrimitive.contentOrNull }
        }
        val binary = root.getValue("binary").jsonArray.map { it.jsonPrimitive.content }.toSet()
        return DatabaseTable(columns, rows, binary)
    }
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
