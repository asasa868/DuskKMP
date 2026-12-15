/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 规范化私有路径，向选择器传递单项或多项临时只读授权。
 */
package io.github.asasa868.dusk.share.file

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import android.content.*
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

public class DuskShareFileProvider : FileProvider()
internal fun checked(file: File, roots: List<File>): File = file.canonicalFile.also { target ->
    require(target.isFile && target.canRead() && roots.any {
        val root = it.canonicalFile
        root == it.absoluteFile && target.path.startsWith(root.path + File.separator)
    })
}
internal actual suspend fun sendFiles(host: Any?, files: List<FileRef>, mime: String, title: String?): Outcome<ShareGrant> {
    val context = (host as Context).applicationContext
    val roots = listOf(context.cacheDir, context.filesDir).map { it.canonicalFile.resolve("share") }
    val uris = ArrayList(files.map {
        val file = checked(it.requireHandle() as File, roots)
        FileProvider.getUriForFile(context, context.packageName + ".dusk.share", file)
    })
    val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = mime
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        clipData = ClipData.newUri(context.contentResolver, title, uris.first()).apply {
            uris.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    return Outcome.Value(ShareGrant { uris.forEach { context.revokeUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } })
}
