package io.github.asasa868.dusk.core.file

import io.github.asasa868.dusk.core.*
import kotlinx.coroutines.CancellationException
import kotlin.time.Clock

/** 绑定原生句柄与宿主身份，不可从路径字符串重建。 */
public class FileRef internal constructor(
    public val owner: String, internal val host: Any, private val handle: Any, public val expiresAtMillis: Long?,
) {
    /** 返回本机已授权的句柄，过期立即拒绝。 */
    public fun requireHandle(): Any {
        check(expiresAtMillis == null || Clock.System.now().toEpochMilliseconds() < expiresAtMillis) { "文件授权已过期" }
        return handle
    }
    internal fun resolve(identity: Any): Any {
        require(host === identity) { "文件授权不属于当前宿主" }
        return requireHandle()
    }
}
/** 无法提供的元数据保持为空。 */
public data class FileInfo(val name: String?, val sizeBytes: Long?, val mediaType: String?, val expiresAtMillis: Long? = null)
/** 仅操作经过当前宿主登记的句柄。 */
public abstract class FileAccess(public val owner: String) {
    init { require(owner.isNotBlank()) }
    /** 登记系统或宿主明确选择的资源。 */
    protected fun grant(handle: Any, expiresAtMillis: Long?): FileRef = FileRef(owner, this, handle, expiresAtMillis)
    /** 验证当前宿主与授权期限，允许目标文件尚未创建。 */
    public fun requireOwned(file: FileRef) { file.resolve(this) }
    /** 读取元数据，授权过期时抛出异常。 */
    public suspend fun stat(file: FileRef): FileInfo = metadata(file.resolve(this)).copy(expiresAtMillis = file.expiresAtMillis)
    /** 按块复制，失败不返回部分字节数。 */
    public suspend fun copyTo(from: FileRef, to: FileRef): Outcome<Long> = try {
        val source = from.resolve(this)
        val destination = to.resolve(this)
        require(source != destination)
        Outcome.Value(transfer(source, destination))
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        Outcome.Failure(DuskFailure("文件授权失效或复制失败", "file_copy_failed"))
    }
    /** 查询已校验的句柄。 */
    protected abstract suspend fun metadata(handle: Any): FileInfo
    /** 返回实际写入长度。 */
    protected abstract suspend fun transfer(from: Any, to: Any): Long
}
