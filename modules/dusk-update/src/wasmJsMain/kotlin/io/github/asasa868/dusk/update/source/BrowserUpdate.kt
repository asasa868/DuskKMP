/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 监听服务工作线程安装完成，未注册时只提示刷新。
 */
package io.github.asasa868.dusk.update.source

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume

private fun update(done: (Int) -> Unit): Unit = js("""
(async () => {
    try {
        const reg = await navigator.serviceWorker?.getRegistration();
        if (!reg) return done(0);
        await reg.update();
        const worker = reg.installing;
        if (!worker) return done(reg.waiting ? 1 : 0);
        const changed = () => {
            if (['installed','activated','redundant'].includes(worker.state)) {
                worker.removeEventListener('statechange',changed);
                done(worker.state === 'redundant' ? -1 : 1);
            }
        };
        worker.addEventListener('statechange',changed);
        changed();
    } catch (_) { done(-1); }
})()
""")
private fun marker(): JsAny = js("new Blob(['ready'])")
public object BrowserUpdate : DuskUpdateDownloader {
    override suspend fun download(info: DuskUpdateInfo): Outcome<FileRef> {
        require(info.platform == "web")
        return when (suspendCancellableCoroutine<Int> { c -> update { c.resume(it) } }) {
            1 -> Outcome.Value(BrowserFileAccess("update").selected(marker()))
            0 -> Outcome.Unsupported("update.refresh", "请手动刷新页面")
            else -> Outcome.Failure(DuskFailure("网页更新失败", "update_failed"))
        }
    }
}
