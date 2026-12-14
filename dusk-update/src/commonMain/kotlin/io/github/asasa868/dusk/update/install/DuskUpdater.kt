/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 记录检查和下载完成时间，安装前重新核验原始授权。
 */
package io.github.asasa868.dusk.update.install

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.update.source.*
import kotlin.time.Clock

public class DuskUpdateException(message: String) : IllegalStateException(message)
public class VerifiedPackage internal constructor(internal val file: FileRef, internal val info: DuskUpdateInfo)
public enum class LaunchState { USER_CONFIRMATION }
internal fun unsupported(): Outcome.Unsupported = Outcome.Unsupported("update.install", "平台没有安卓包管理器")
internal expect suspend fun verifyPackage(host: Any?, file: FileRef, info: DuskUpdateInfo): Outcome<VerifiedPackage>
internal expect fun launchPackage(host: Any?, pkg: VerifiedPackage): Outcome<LaunchState>
internal suspend fun <T> guarded(block: suspend () -> Outcome<T>): Outcome<T> = try { block() }
catch (error: Exception) {
    if (error is CancellationException) throw error
    Outcome.Failure(DuskFailure("更新操作失败", (error as? DuskUpdateException)?.message ?: "update_failed"))
}
public class DuskUpdater internal constructor(
    private val source: DuskUpdateSource, private val downloader: DuskUpdateDownloader, private val host: Any?,
) {
    public var checkedAtMillis: Long? = null
        private set
    public var downloadedAtMillis: Long? = null
        private set
    public suspend fun check(): Outcome<DuskUpdateInfo?> = guarded {
        Outcome.Value(source.check()).also { checkedAtMillis = Clock.System.now().toEpochMilliseconds() }
    }
    public suspend fun download(info: DuskUpdateInfo): Outcome<FileRef> = guarded {
        downloader.download(info).also { if (it is Outcome.Value) downloadedAtMillis = Clock.System.now().toEpochMilliseconds() }
    }
    public suspend fun verify(file: FileRef, info: DuskUpdateInfo): Outcome<VerifiedPackage> = guarded { verifyPackage(host, file, info) }
    public suspend fun install(pkg: VerifiedPackage): Outcome<LaunchState> = guarded {
        when (val result = verify(pkg.file, pkg.info)) {
            is Outcome.Value -> launchPackage(host, result.value)
            is Outcome.Failure -> result
            is Outcome.Unsupported -> result
        }
    }
}
