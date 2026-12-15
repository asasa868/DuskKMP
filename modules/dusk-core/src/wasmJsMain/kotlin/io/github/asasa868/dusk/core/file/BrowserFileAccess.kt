package io.github.asasa868.dusk.core.file

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.JsAny
import kotlinx.coroutines.suspendCancellableCoroutine

private fun inspect(file: JsAny, done: (String?, Double, String?) -> Unit, fail: () -> Unit): Unit = js("""
(async () => {
    try {
        const blob = file.getFile ? await file.getFile() : file;
        if (!(blob instanceof Blob)) throw Error();
        done(blob.name ?? null, blob.size, blob.type || null);
    } catch (_) { fail(); }
})()
""")
private fun copy(source: JsAny, target: JsAny, active: () -> Boolean, done: (Double) -> Unit, fail: () -> Unit): Unit = js("""
(async () => {
    let output;
    try {
        if (source === target || (source.isSameEntry && await source.isSameEntry(target))) throw Error();
        const blob = source.getFile ? await source.getFile() : source;
        if (!(blob instanceof Blob)) throw Error();
        output = await target.createWritable();
        for (let pos = 0; pos < blob.size; pos += 65536) {
            if (!active()) throw Error();
            await output.write(blob.slice(pos, pos + 65536));
        }
        if (!active()) throw Error();
        await output.close();
        done(blob.size);
    } catch (_) { try { await output?.abort(); } finally { fail(); } }
})()
""")

/** 接受文件、二进制对象和已授权的文件系统句柄。 */
public class BrowserFileAccess(owner: String) : FileAccess(owner) {
    private class Handle(val file: JsAny)
    public companion object {
        /** 按原授权对象读取二进制资源，保留有效期检查。 */
        public fun blob(ref: FileRef): JsAny = (ref.host as BrowserFileAccess).browserHandle(ref)
    }
    /** 授权从浏览器选择器取得。 */
    public fun selected(file: JsAny, expiresAtMillis: Long? = null): FileRef = grant(Handle(file), expiresAtMillis)
    /** 供同一宿主的分块传输复用文件授权。 */
    public fun browserHandle(file: FileRef): JsAny = (file.resolve(this) as Handle).file
    /** 日志分区仅限当前来源内的数据库。 */
    public fun directory(name: String): FileRef {
        require(name.isNotBlank())
        return grant(owner + "." + name, null)
    }
    override suspend fun metadata(handle: Any): FileInfo = suspendCancellableCoroutine { result ->
        inspect((handle as Handle).file, { name, size, type -> result.resume(FileInfo(name, size.toLong(), type)) },
            { result.resumeWithException(IllegalStateException("无法读取文件")) })
    }
    override suspend fun transfer(from: Any, to: Any): Long = suspendCancellableCoroutine { result ->
        copy((from as Handle).file, (to as Handle).file, { result.isActive }, { result.resume(it.toLong()) },
            { result.resumeWithException(IllegalStateException("写入被拒绝")) })
    }
}
