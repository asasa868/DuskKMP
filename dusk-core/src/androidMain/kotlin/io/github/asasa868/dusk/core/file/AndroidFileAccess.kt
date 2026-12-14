package io.github.asasa868.dusk.core.file

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 从系统内容提供者按需读取，不把内容地址转换为磁盘路径。 */
public class AndroidFileAccess(owner: String, private val resolver: ContentResolver) : FileAccess(owner) {
    /** 登记内容选择器返回的授权。 */
    public fun selected(uri: Uri, expiresAtMillis: Long? = null): FileRef {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
        return grant(uri, expiresAtMillis)
    }
    /** 为宿主私有日志目录创建本机句柄。 */
    public fun directory(directory: File): FileRef = grant(directory.canonicalFile, null)

    override suspend fun metadata(handle: Any): FileInfo = withContext(Dispatchers.IO) {
        val uri = handle as Uri
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        checkNotNull(resolver.query(uri, columns, null, null, null)).use { cursor ->
            check(cursor.moveToFirst())
            val name = cursor.getColumnIndex(columns[0]).takeIf { it >= 0 }?.let(cursor::getString)
            val size = cursor.getColumnIndex(columns[1]).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
            FileInfo(name, size?.takeIf { it >= 0 }, resolver.getType(uri))
        }
    }
    override suspend fun transfer(from: Any, to: Any): Long = withContext(Dispatchers.IO) {
        checkNotNull(resolver.openInputStream(from as Uri)).use { input ->
            checkNotNull(resolver.openOutputStream(to as Uri, "wt")).use { input.transferChunks(it) }
        }
    }
}
