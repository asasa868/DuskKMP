/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 读取原始方向并按八种变换绘制到新文件。
 */
package io.github.asasa868.dusk.media.image

import io.github.asasa868.dusk.core.file.*
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import java.awt.image.BufferedImage
import java.awt.RenderingHints
import java.io.File
import javax.imageio.*
import kotlinx.coroutines.*

internal actual suspend fun inspect(src: FileRef): Exif? = withContext(Dispatchers.IO) {
    val data = ImageMetadataReader.readMetadata(src.requireHandle() as File).getFirstDirectoryOfType(ExifIFD0Directory::class.java)
    data?.let { Exif(it.getInteger(274) ?: 1, it.getInteger(256), it.getInteger(257), it.getString(272)) }
}
internal actual suspend fun encode(src: FileRef, options: ImageOptions): FileRef? = withContext(Dispatchers.IO) {
    val format = options.format.name.lowercase()
    val writers = ImageIO.getImageWritersByFormatName(format)
    if (!writers.hasNext()) return@withContext null
    val input = requireNotNull(ImageIO.read(src.requireHandle() as File))
    val orientation = DuskImages.readExif(src)?.orientation ?: 1
    val (w,h) = options.resize(input.width, input.height)
    val out = BufferedImage(if (orientation in 5..8) h else w, if (orientation in 5..8) w else h, BufferedImage.TYPE_INT_RGB)
    val g = out.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.translate(out.width / 2.0, out.height / 2.0)
        g.rotate(when (orientation) { 3,4 -> Math.PI; 5,8 -> -Math.PI / 2; 6,7 -> Math.PI / 2; else -> 0.0 })
        if (orientation in listOf(2,4,5,7)) g.scale(-1.0, 1.0)
        g.translate(-w / 2.0, -h / 2.0)
        g.drawImage(input, 0, 0, w, h, null)
    } finally { g.dispose() }
    val file = File.createTempFile("dusk-", ".$format")
    val writer = writers.next()
    try {
        ImageIO.createImageOutputStream(file).use {
            writer.output = it
            val params = writer.defaultWriteParam
            params.compressionMode = ImageWriteParam.MODE_EXPLICIT
            params.compressionQuality = options.quality / 100f
            writer.write(null, IIOImage(out,null,null), params)
        }
        check(options.format.matches(file.inputStream().use { it.readNBytes(12) }))
        ensureActive()
        DesktopFileAccess("images").selected(file)
    } catch (e: Exception) { file.delete(); throw e } finally { writer.dispose() }
}
