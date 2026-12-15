/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:12"
 * @version 0.1.0-alpha01
 * @description 仅在活动可见时提交系统提示。
 */
package io.github.asasa868.dusk.compose.overlay

import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*

@Composable internal actual fun platformToast(): ToastTarget {
    val host = LocalActivity.current
    return remember(host) { ToastTarget { text, long ->
        if (host == null || host.isFinishing || host.isDestroyed || !host.window.decorView.isShown) false
        else {
            Toast.makeText(host, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
            true
        }
    } }
}
