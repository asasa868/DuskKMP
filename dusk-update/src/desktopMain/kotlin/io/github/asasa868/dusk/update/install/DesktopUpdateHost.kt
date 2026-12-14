/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 宿主验证签名与版本后交由系统安装器处理。
 */
package io.github.asasa868.dusk.update.install

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.update.source.*
import java.io.File
import java.awt.Desktop

public class DesktopUpdateHost(
    private val updater: DuskUpdater, private val currentVersion: Long,
    private val verifySignatureAndVersion: (File, Long) -> Boolean,
    private val launch: (File) -> Unit = { Desktop.getDesktop().open(it) },
) : UpdateHost {
    override suspend fun apply(info: DuskUpdateInfo): Outcome<UpdateState> = guarded {
        require(info.platform == desktopPlatform && info.versionCode > currentVersion)
        updater.download(info).then { ref -> withContext(Dispatchers.IO) {
            val file = ref.requireHandle() as File
            verifyBytes(file, info)
            check(verifySignatureAndVersion(file, info.versionCode))
            verifyBytes(file, info)
            launch(file)
            Outcome.Value(UpdateState.USER_CONFIRMATION)
        } }
    }
}
