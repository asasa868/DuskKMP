/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 忽略行尾填充和交错色度间隔，逐平面输出紧排列数据。
 */
package io.github.asasa868.dusk.camera.capture

public object DuskYuvPacker {
    public data class Plane(val bytes: ByteArray, val rowStride: Int, val pixelStride: Int)
    public fun pack(width: Int, height: Int, planes: List<Plane>): ByteArray {
        require(width > 0 && height > 0 && planes.size == 3)
        val cw = (width + 1) / 2
        val ch = (height + 1) / 2
        val out = ByteArray(width * height + 2 * cw * ch)
        var index = 0
        planes.forEachIndexed { n, plane ->
            val w = if (n == 0) width else cw
            val h = if (n == 0) height else ch
            require(plane.pixelStride > 0 && plane.rowStride >= (w - 1) * plane.pixelStride + 1)
            repeat(h) { y -> repeat(w) { x -> out[index++] = plane.bytes[y * plane.rowStride + x * plane.pixelStride] } }
        }
        return out
    }
}
