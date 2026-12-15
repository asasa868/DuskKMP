/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:24"
 * @version 0.1.0-alpha01
 * @description 使用浏览器动画帧间隔和性能标记，指标独立于安卓掉帧。
 */
package io.github.asasa868.dusk.telemetry.jank

import androidx.compose.runtime.*
import kotlinx.coroutines.CoroutineScope

private fun watch(frame: (Double) -> Unit): JsAny = js("""(() => {
 let prior, id;
 function next(now) {
   if (prior !== undefined && !document.hidden) frame(now - prior);
   prior = now;
   id = requestAnimationFrame(next);
 }
 id = requestAnimationFrame(next);
 return () => cancelAnimationFrame(id);
})()""")
private fun cancelFrames(stop: JsAny): Unit = js("stop()")
private fun mark(): Unit = js("performance.mark('dusk.web.fully_drawn')")
private fun visible(): Boolean = js("!document.hidden")

@Composable internal actual fun platformWindow(resumed: Boolean): WindowRef? = remember(resumed) { object : WindowRef {
    override val metric = "dusk.web.raf_interval"
    override val foreground get() = resumed && visible()
    override fun listen(scope: CoroutineScope, frame: (Long) -> Unit): () -> Unit {
        val stop = watch { frame((it * 1_000_000).toLong()) }
        return { cancelFrames(stop) }
    }
    override fun fullyDrawn() = mark()
} }
