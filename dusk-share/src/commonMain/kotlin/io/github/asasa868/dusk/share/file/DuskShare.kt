/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 仅撤销本次授予的读取权限，接收方已有副本无法收回。
 */
package io.github.asasa868.dusk.share.file

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*

public class ShareGrant internal constructor(internal val revokeAction: (() -> Unit)? = null)
public class DuskShare(private val host: Any? = null) {
    public suspend fun send(files: List<FileRef>, mime: String, title: String? = null): Outcome<ShareGrant> = try {
        require(files.isNotEmpty() && mime.matches(Regex("[^/\\s]+/[^/\\s]+")))
        sendFiles(host, files.toList(), mime, title)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Outcome.Failure(DuskFailure("文件不可分享或已取消", "share_failed"))
    }
    public fun revoke(grant: ShareGrant): Outcome<Unit> = try {
        grant.revokeAction?.let { Outcome.Value(it()) } ?: Outcome.Unsupported("share.revoke", "已交付副本无法撤回")
    } catch (_: Exception) { Outcome.Failure(DuskFailure("撤销失败", "revoke_failed")) }
}
internal expect suspend fun sendFiles(host: Any?, files: List<FileRef>, mime: String, title: String?): Outcome<ShareGrant>
