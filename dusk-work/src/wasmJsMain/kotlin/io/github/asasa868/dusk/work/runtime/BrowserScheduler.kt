/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 注册可用的后台同步，未获支持时由页面恢复队列。
 */
package io.github.asasa868.dusk.work.runtime

private fun requestSync(id: String): Unit = js("""
(async () => {
    try {
        const registration = await navigator.serviceWorker?.getRegistration();
        await registration?.sync?.register('dusk.' + id);
    } catch (_) { /* 下次进入前台继续。 */ }
})()
""")
internal actual fun scheduler(host: Any?, run: suspend (String) -> Unit): Scheduler = object : LocalScheduler() {
    override suspend fun schedule(id: String, strict: Boolean) { requestSync(id) }
}
