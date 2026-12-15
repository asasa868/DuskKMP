/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 验证后再请求用户安装。
 */
package io.github.asasa868.dusk.update.install

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.update.source.*

public class AndroidUpdateHost(private val updater: DuskUpdater) : UpdateHost {
    override suspend fun apply(info: DuskUpdateInfo): Outcome<UpdateState> = updater.download(info).then { file ->
        updater.verify(file, info).then { pkg -> updater.install(pkg).then { Outcome.Value(UpdateState.USER_CONFIRMATION) } }
    }
}
