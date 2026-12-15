/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 核对安卓平台脚本转义、主框架 token 包装与策略判定。
 */
package io.github.asasa868.dusk.webview.core

import kotlin.test.*

class WebViewAndroidTest {
    @Test fun scriptLiteralAndTokenWrapper() {
        assertEquals("a\\'b\\\\c\\u003c/script\\u003e", jsStringLiteral("a'b\\c</script>"))
        val script = tokenWrapperScript("abc123")
        assertTrue(script.contains("window.top!==window.self"))
        assertTrue(script.contains("native.postMessage(token,String(raw))"))
        assertTrue(script.contains("abc123"))
        assertTrue(script.contains("__duskWrapped"))
        assertTrue(script.contains("setInterval"))
        val policy = DuskWebViewPolicy(dataDirectorySuffix = "dusk-m7")
        assertFalse(policy.isUrlAllowed("file:///data/data/x"))
    }
}
