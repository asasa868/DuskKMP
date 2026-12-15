/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 通过宿主控制器展示系统分享面板。
 */
package io.github.asasa868.dusk.share.file

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import platform.Foundation.NSURL
import platform.UIKit.*

internal actual suspend fun sendFiles(host: Any?, files: List<FileRef>, mime: String, title: String?): Outcome<ShareGrant> = withContext(Dispatchers.Main) {
    val owner = host as UIViewController
    val controller = UIActivityViewController(files.map { it.requireHandle() as NSURL }, null)
    controller.popoverPresentationController?.sourceView = owner.view
    owner.presentViewController(controller, animated = true, completion = null)
    Outcome.Value(ShareGrant())
}
