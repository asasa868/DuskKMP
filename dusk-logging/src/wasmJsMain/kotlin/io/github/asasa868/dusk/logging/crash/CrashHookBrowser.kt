package io.github.asasa868.dusk.logging.crash

import io.github.asasa868.dusk.core.DuskResource
import kotlin.js.JsAny

private fun addHooks(report: (String) -> Unit): JsAny = js("""
(() => {
    const error = event => report(String(event.message ?? 'error'));
    const rejection = event => report(String(event.reason?.message ?? event.reason ?? 'unhandledrejection'));
    globalThis.addEventListener('error', error);
    globalThis.addEventListener('unhandledrejection', rejection);
    return () => {
        globalThis.removeEventListener('error', error);
        globalThis.removeEventListener('unhandledrejection', rejection);
    };
})()
""")
private fun removeHooks(handle: JsAny): Unit = js("handle()")
internal actual fun installHook(report: (String) -> Unit): DuskResource = object : DuskResource {
    private val handle = addHooks(report)
    override suspend fun close() { removeHooks(handle) }
}
