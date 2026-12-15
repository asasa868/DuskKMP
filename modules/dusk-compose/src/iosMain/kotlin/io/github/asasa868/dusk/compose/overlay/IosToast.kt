/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:12"
 * @version 0.1.0-alpha01
 * @description 在当前窗口展示并朗读系统提示。
 */
package io.github.asasa868.dusk.compose.overlay

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import platform.UIKit.*

@Composable internal actual fun platformToast(): ToastTarget {
    val scope = rememberCoroutineScope()
    return remember { ToastTarget { text, long ->
        val host = UIApplication.sharedApplication.keyWindow
        if (host == null) false else {
            val label = UILabel().apply {
                this.text = text
                backgroundColor = UIColor.blackColor
                textColor = UIColor.whiteColor
                sizeToFit()
                center = host.center
            }
            host.addSubview(label)
            UIAccessibilityPostNotification(UIAccessibilityAnnouncementNotification, text)
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try { delay(if (long) 3500L else 2000L) } finally { label.removeFromSuperview() }
            }
            true
        }
    } }
}
