/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 按宿主绑定下载器和安装上下文。
 */
package io.github.asasa868.dusk.update

import io.github.asasa868.dusk.update.source.*
import io.github.asasa868.dusk.update.install.DuskUpdater

public class DuskUpdate(private val downloader: DuskUpdateDownloader, private val host: Any? = null) {
    public fun updater(source: DuskUpdateSource): DuskUpdater = DuskUpdater(source, downloader, host)
}
