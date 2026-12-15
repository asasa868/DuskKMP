/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 按方向与镜像校正采样位图，内容提供者只暴露新副本。
 */
package io.github.asasa868.dusk.media.image

import android.graphics.*
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import io.github.asasa868.dusk.core.file.*
import io.github.asasa868.dusk.media.config.app
import java.io.File
import kotlinx.coroutines.*

public class ImageProvider : FileProvider()
private fun FileRef.open() = checkNotNull(app.contentResolver.openInputStream(requireHandle() as Uri))
internal actual suspend fun inspect(src: FileRef): Exif? = withContext(Dispatchers.IO) {
    src.open().use {
        val data = ExifInterface(it)
        Exif(data.getAttributeInt(ExifInterface.TAG_ORIENTATION,1), data.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH,0),
            data.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH,0), data.getAttribute(ExifInterface.TAG_MODEL))
    }
}
internal actual suspend fun encode(src: FileRef, options: ImageOptions): FileRef? = withContext(Dispatchers.IO) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    src.open().use { BitmapFactory.decodeStream(it,null,bounds) }
    bounds.inJustDecodeBounds = false
    while (maxOf(bounds.outWidth,bounds.outHeight) / bounds.inSampleSize.coerceAtLeast(1) / 2 >= options.longEdge) {
        bounds.inSampleSize = bounds.inSampleSize.coerceAtLeast(1) * 2
    }
    val exif = src.open().use { ExifInterface(it) }
    val bitmap = src.open().use { checkNotNull(BitmapFactory.decodeStream(it,null,bounds)) }
    val (w,h) = options.resize(bitmap.width, bitmap.height)
    val matrix = Matrix().apply {
        setScale((if (exif.isFlipped) -1 else 1) * w.toFloat() / bitmap.width, h.toFloat() / bitmap.height)
        postRotate(exif.rotationDegrees.toFloat())
    }
    val output = Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
    val webp = options.format == ImageFormat.WEBP
    val file = File.createTempFile("image", if (webp) ".webp" else ".jpg", File(app.cacheDir,"dusk-images").apply { mkdirs() })
    try {
        file.outputStream().use { check(output.compress(if (webp) Bitmap.CompressFormat.WEBP else Bitmap.CompressFormat.JPEG, options.quality,it)) }
        check(options.format.matches(ByteArray(12).also { bytes -> file.inputStream().use { it.read(bytes) } }))
        ensureActive()
        AndroidFileAccess("images",app.contentResolver).selected(FileProvider.getUriForFile(app,app.packageName+".dusk.images",file))
    } catch (e: Exception) { file.delete(); throw e } finally { output.recycle(); if (bitmap !== output) bitmap.recycle() }
}
