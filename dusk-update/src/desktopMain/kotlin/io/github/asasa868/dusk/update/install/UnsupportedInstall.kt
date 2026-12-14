/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 平台没有安卓包管理器，拒绝验证及启动安卓安装。
 */
package io.github.asasa868.dusk.update.install

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.update.source.*

internal actual suspend fun verifyPackage(host: Any?, file: FileRef, info: DuskUpdateInfo): Outcome<VerifiedPackage> = unsupported()
internal actual fun launchPackage(host: Any?, pkg: VerifiedPackage): Outcome<LaunchState> = unsupported()
