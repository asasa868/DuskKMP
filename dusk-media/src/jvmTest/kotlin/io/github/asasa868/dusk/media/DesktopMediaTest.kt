/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 以真实本地请求验证缓存范围、头隔离和原图不变。
 */
package io.github.asasa868.dusk.media

import io.github.asasa868.dusk.media.player.*
import io.github.asasa868.dusk.media.image.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import java.awt.image.BufferedImage
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import kotlin.io.path.createTempDirectory
import kotlin.test.*
class DesktopMediaTest {
    @Test fun cacheAndImages() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val requests = AtomicInteger()
        val dir = createTempDirectory().toFile()
        try {
            server.createContext("/") { exchange ->
                requests.incrementAndGet()
                val bytes = exchange.requestHeaders.getFirst("X-Dusk").toByteArray()
                exchange.sendResponseHeaders(200,bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
            val cache = Segments(dir,1024)
            for (key in listOf("one","two")) repeat(2) {
                val item = DuskMediaItem("http://127.0.0.1:" + server.address.port + "/media",mapOf("X-Dusk" to key))
                assertEquals(key,cache.read(item).decodeToString())
            }
            assertEquals(2,requests.get())
            val file = dir.resolve("source.jpg")
            ImageIO.write(BufferedImage(4096,128,BufferedImage.TYPE_INT_RGB),"jpeg",file)
            fun digest() = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            val before = digest()
            val src = DesktopFileAccess("test").selected(file)
            val copy = assertIs<Outcome.Value<FileRef>>(DuskImages.compress(src)).value.requireHandle() as java.io.File
            try {
                assertEquals(2048,ImageIO.read(copy).width)
                assertTrue(ImageFormat.JPEG.matches(copy.readBytes()))
                assertContentEquals(before,digest())
            } finally { copy.delete() }
        } finally { server.stop(0); dir.deleteRecursively() }
    }
}
