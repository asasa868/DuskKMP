/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:06"
 * @version 0.1.0-alpha01
 * @description 在文件授权范围内读取方向，绘制校正后的副本并核对编码签名。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.media.image

import io.github.asasa868.dusk.core.file.*
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import platform.CoreGraphics.*
import platform.Foundation.*
import platform.UIKit.*

private inline fun <T> FileRef.withImage(block: (UIImage) -> T): T {
    val url = requireHandle() as NSURL
    val acquired = url.startAccessingSecurityScopedResource()
    try {
        return block(checkNotNull(UIImage.imageWithContentsOfFile(checkNotNull(url.path))))
    } finally {
        if (acquired) url.stopAccessingSecurityScopedResource()
    }
}

internal actual suspend fun inspect(src: FileRef): Exif? = withContext(Dispatchers.Default) {
    src.withImage { image ->
        val raw = checkNotNull(image.CGImage)
        val orientation = listOf(1, 3, 8, 6, 2, 4, 5, 7)[image.imageOrientation.value.toInt()]
        Exif(orientation, CGImageGetWidth(raw).toInt(), CGImageGetHeight(raw).toInt())
    }
}

internal actual suspend fun encode(src: FileRef, options: ImageOptions): FileRef? = withContext(Dispatchers.Default) {
    if (options.format != ImageFormat.JPEG) return@withContext null
    src.withImage { image ->
        val (w, h) = image.size.useContents {
            options.resize((width * image.scale).toInt(), (height * image.scale).toInt())
        }
        UIGraphicsBeginImageContextWithOptions(CGSizeMake(w.toDouble(), h.toDouble()), true, 1.0)
        val copy = try {
            image.drawInRect(CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()))
            checkNotNull(UIGraphicsGetImageFromCurrentImageContext())
        } finally { UIGraphicsEndImageContext() }
        val bytes = checkNotNull(UIImageJPEGRepresentation(copy, options.quality / 100.0))
        check(bytes.length >= 3uL && options.format.matches(checkNotNull(bytes.bytes).readBytes(3)))
        val url = NSURL.fileURLWithPath(NSTemporaryDirectory() + NSUUID().UUIDString + ".jpg")
        check(bytes.writeToURL(url, atomically = true))
        IosFileAccess("images").selected(url)
    }
}
