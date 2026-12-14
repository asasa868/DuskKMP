/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 使用浏览器原生方向解码与画布重编码，核对实际字节签名。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.media.image

import io.github.asasa868.dusk.core.file.*
import kotlin.coroutines.*
import kotlinx.coroutines.suspendCancellableCoroutine

@JsModule("exifr")
private external object Exifr : JsAny
private fun read(lib: JsAny, input: JsAny, done: (Int,Int,Int,String?) -> Unit): Unit = js("""
(async () => {
    try {
        const blob = input.getFile ? await input.getFile() : input;
        const exif = await (lib.default||lib).parse(blob,{translateValues:false});
        done(exif?.Orientation||0,exif?.ExifImageWidth||0,exif?.ExifImageHeight||0,exif?.Model||null);
    } catch (_) { done(0,0,0,null); }
})()
""")
internal actual suspend fun inspect(src: FileRef): Exif? = suspendCancellableCoroutine { cont ->
    read(Exifr, BrowserFileAccess.blob(src)) { o,w,h,m -> cont.resume(if (o == 0 && m == null) null else Exif(o.coerceIn(1,8),w,h,m)) }
}
private fun draw(input: JsAny, edge: Int, quality: Int, webp: Boolean, done: (JsAny?,Boolean) -> Unit): Unit = js("""
(async () => {
    let image;
    try {
        image = await createImageBitmap(input.getFile ? await input.getFile() : input,{imageOrientation:'from-image'});
        const c=document.createElement('canvas'), s=Math.min(1,edge/Math.max(image.width,image.height));
        c.width=Math.max(1,Math.round(image.width*s)); c.height=Math.max(1,Math.round(image.height*s));
        c.getContext('2d').drawImage(image,0,0,c.width,c.height);
        const mime=webp?'image/webp':'image/jpeg';
        const out=await new Promise(resolve=>c.toBlob(resolve,mime,quality/100));
        const b=new Uint8Array(await out.slice(0,12).arrayBuffer());
        const valid=webp?String.fromCharCode(...b.slice(0,4),...b.slice(8,12))==='RIFFWEBP':b[0]===255&&b[1]===216&&b[2]===255;
        done(out.type===mime&&valid?out:null,false);
    } catch (_) { done(null,true); } finally { image?.close(); }
})()
""")
internal actual suspend fun encode(src: FileRef, options: ImageOptions): FileRef? = suspendCancellableCoroutine { cont ->
    draw(BrowserFileAccess.blob(src), options.longEdge, options.quality, options.format == ImageFormat.WEBP) { blob,failed ->
        if (failed) cont.resumeWithException(IllegalArgumentException())
        else cont.resume(blob?.let { BrowserFileAccess("images").selected(it) })
    }
}
