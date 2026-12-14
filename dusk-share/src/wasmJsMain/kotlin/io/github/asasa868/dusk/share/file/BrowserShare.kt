/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 在手势有效期内探测文件分享能力，不索取额外授权。
 */
package io.github.asasa868.dusk.share.file

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume

private fun array(): JsAny = js("[]")
private fun add(items: JsAny, blob: JsAny, mime: String): Unit = js("items.push(blob instanceof File ? blob : new File([blob], 'file-'+items.length, {type:mime}))")
private fun share(items: JsAny, title: String?, done: (Int) -> Unit): Unit = js("""
(() => {
    const data = {files:items, title:title || ''};
    if (!navigator.userActivation?.isActive || !navigator.share || !navigator.canShare?.(data)) return done(0);
    navigator.share(data).then(() => done(1), () => done(-1));
})()
""")
internal actual suspend fun sendFiles(host: Any?, files: List<FileRef>, mime: String, title: String?): Outcome<ShareGrant> {
    val items = array()
    for (file in files) add(items, BrowserFileAccess.blob(file), mime)
    return when (suspendCancellableCoroutine<Int> { c -> share(items, title) { c.resume(it) } }) {
        1 -> Outcome.Value(ShareGrant())
        0 -> Outcome.Unsupported("share.file", "需要用户手势及浏览器文件分享支持")
        else -> Outcome.Failure(DuskFailure("分享取消或拒绝", "share_denied"))
    }
}
