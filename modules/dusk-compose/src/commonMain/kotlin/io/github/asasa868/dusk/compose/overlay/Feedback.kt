/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:12"
 * @version 0.1.0-alpha01
 * @description 显式绑定当前宿主，直接与降级提示共用开关。
 */
package io.github.asasa868.dusk.compose.overlay

import androidx.compose.runtime.*
import io.github.asasa868.dusk.core.*

public fun interface ToastTarget {
    public fun show(text: String, long: Boolean): Boolean
}

/** 宿主销毁后释放引用，外部保留的门面随即失效。 */
public class Feedback(target: ToastTarget? = null, public var toastEnabled: Boolean = true) {
    internal var target: ToastTarget? = target
    public fun toast(text: String, long: Boolean = false): Outcome<Unit> {
        require(text.isNotBlank())
        if (!toastEnabled) return Outcome.Unsupported("toast", "提示已禁用")
        return try {
            if (target?.show(text, long) == true) Outcome.Value(Unit)
            else Outcome.Unsupported("toast", "没有活动宿主")
        } catch (_: Exception) { Outcome.Failure(DuskFailure("提示失败", "toast_failed")) }
    }
}

public val LocalFeedback: ProvidableCompositionLocal<Feedback> = staticCompositionLocalOf { Feedback() }
@Composable internal expect fun platformToast(): ToastTarget

@Composable
public fun rememberFeedback(toastEnabled: Boolean = true): Feedback {
    val feedback = remember { Feedback() }
    val target = platformToast()
    SideEffect { feedback.toastEnabled = toastEnabled }
    DisposableEffect(target) {
        feedback.target = target
        onDispose { feedback.target = null }
    }
    return feedback
}
