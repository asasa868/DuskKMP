/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 统一副本编码参数和方向信息，拒绝格式与文件签名不符的结果。
 */
package io.github.asasa868.dusk.media.image

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.FileRef
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

public enum class ImageFormat { JPEG, WEBP }
public data class ImageOptions(val longEdge: Int = 2048, val quality: Int = 85, val format: ImageFormat = ImageFormat.JPEG) {
    init { require(longEdge > 0 && quality in 0..100) }
    internal fun resize(w: Int, h: Int): Pair<Int, Int> {
        val scale = minOf(1.0, longEdge.toDouble() / maxOf(w,h))
        return maxOf(1,(w * scale).roundToInt()) to maxOf(1,(h * scale).roundToInt())
    }
}
public data class Exif(val orientation: Int, val width: Int? = null, val height: Int? = null, val model: String? = null)
internal fun ImageFormat.matches(bytes: ByteArray): Boolean = when (this) {
    ImageFormat.JPEG -> bytes.size >= 3 && bytes[0] == (-1).toByte() && bytes[1] == (-40).toByte() && bytes[2] == (-1).toByte()
    ImageFormat.WEBP -> bytes.size >= 12 && bytes.decodeToString(0,4) == "RIFF" && bytes.decodeToString(8,12) == "WEBP"
}
internal expect suspend fun inspect(src: FileRef): Exif?
internal expect suspend fun encode(src: FileRef, options: ImageOptions): FileRef?
public object DuskImages {
    public suspend fun readExif(src: FileRef): Exif? = try { inspect(src) } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }
    public suspend fun rotateByExif(src: FileRef): Outcome<FileRef> = compress(src, ImageOptions(Int.MAX_VALUE, 100))
    public suspend fun compress(src: FileRef, opts: ImageOptions = ImageOptions()): Outcome<FileRef> = try {
        encode(src, opts)?.let { Outcome.Value(it) } ?: Outcome.Unsupported("image.encode", "缺少指定格式编码器")
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Outcome.Failure(DuskFailure("图像读取或编码失败", "image_io"))
    }
}
