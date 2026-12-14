/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 页面内使用原生进度元素，不主动请求系统权限。
 */
package io.github.asasa868.dusk.work.notification

private fun display(key: String, percent: Int): Unit = js("""
(() => {
    let item = document.getElementById(key);
    if (percent === -2) return item?.remove();
    if (!item) {
        item = document.createElement('progress');
        item.id = key;
        item.max = 100;
        item.setAttribute('aria-label','任务进度');
        document.body.appendChild(item);
    }
    if (percent < 0) item.removeAttribute('value'); else item.value = percent;
})()
""")
internal actual fun indicator(host: Any?, type: DuskForegroundServiceType): Indicator = object : Indicator {
    override suspend fun show(id: String, percent: Int?) = display("dusk-progress-$id", percent ?: -1)
    override fun cancel(id: String) = display("dusk-progress-$id", -2)
}
