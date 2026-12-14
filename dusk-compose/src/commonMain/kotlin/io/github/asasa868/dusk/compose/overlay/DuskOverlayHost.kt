/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:20"
 * @version 0.1.0-alpha01
 * @description 活动窗口独占浮层，退出时终止待决操作并清空显示状态。
 */
package io.github.asasa868.dusk.compose.overlay

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

public data class DialogRequest(public val text: String, public val result: (Boolean) -> Unit)
internal data class Notice(val text: String, val action: String?, val result: (Boolean) -> Unit)

/** 由界面线程调用，宿主交接时不重放旧操作。 */
public class OverlayController(private val feedback: Feedback) {
    private var owner by mutableStateOf<Any?>(null)
    internal var notices = Channel<Notice>(16, onUndeliveredElement = { it.result(false) })
    internal var dialog by mutableStateOf<DialogRequest?>(null)
    internal var loading by mutableStateOf<String?>(null)
    internal fun owns(token: Any): Boolean = owner === token
    internal fun acquire(token: Any): Boolean {
        if (owner != null) return false
        owner = token
        return true
    }
    internal fun release(token: Any) {
        if (!owns(token)) return
        owner = null
        loading = null
        val queue = notices
        notices = Channel(16, onUndeliveredElement = { it.result(false) })
        queue.cancel()
        resolve(false)
    }
    internal fun resolve(accepted: Boolean) {
        val request = dialog
        dialog = null
        request?.result?.invoke(accepted)
    }
    public fun snackbar(text: String, action: String? = null, result: (Boolean) -> Unit = {}) {
        if (owner == null || !notices.trySend(Notice(text, action, result)).isSuccess) {
            feedback.toast(text)
            result(false)
        }
    }
    public fun dialog(req: DialogRequest) {
        if (owner == null || dialog != null) req.result(false) else dialog = req
    }
    public fun showLoading(text: String?) { if (owner != null) loading = text.orEmpty() }
    public fun dismissLoading() { loading = null }
}

@Composable public fun DuskOverlayCollector(controller: OverlayController, content: @Composable () -> Unit) {
    val token = remember(controller) { Any() }
    val phase by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    if (phase == Lifecycle.State.RESUMED) {
        val owner = controller.owns(token)
        DisposableEffect(controller, token, owner) {
            if (!owner) controller.acquire(token)
            onDispose { }
        }
        DisposableEffect(controller, token) { onDispose { controller.release(token) } }
        if (owner) content()
    }
}

@Composable public fun DuskOverlayHost(controller: OverlayController) {
    DuskOverlayCollector(controller) {
        val state = remember { SnackbarHostState() }
        LaunchedEffect(controller) {
            for (notice in controller.notices) {
                var accepted = false
                try { accepted = state.showSnackbar(notice.text, notice.action) == SnackbarResult.ActionPerformed }
                finally { notice.result(accepted) }
            }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { SnackbarHost(state) }
        controller.dialog?.let { request ->
            AlertDialog(onDismissRequest = { controller.resolve(false) }, text = { Text(request.text) },
                confirmButton = { TextButton({ controller.resolve(true) }) { Text("确定") } },
                dismissButton = { TextButton({ controller.resolve(false) }) { Text("取消") } })
        }
        controller.loading?.let { text -> Dialog(onDismissRequest = {}) {
            Surface { Column { CircularProgressIndicator(); if (text.isNotEmpty()) Text(text) } }
        } }
    }
}
