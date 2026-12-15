/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 网页自适应流按请求隔离分段缓存，原生播放不能附带指定头时拒绝。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.media.player

import io.github.asasa868.dusk.media.config.DuskMediaConfig

@JsModule("shaka-player")
private external object Shaka : JsAny
internal actual fun engine(config: DuskMediaConfig): DuskPlayerEngine = BrowserPlayer(config)
private fun createVideo(): JsAny = js("document.createElement('video')")
private fun headers(): JsAny = js("Object.create(null)")
private fun put(map: JsAny, name: String, value: String): Unit = js("map[name]=value")
private fun load(video: JsAny, url: String, fields: JsAny, limit: Double, lib: JsAny): Unit = js("""
(() => {
    const token = video.duskToken = {};
    const previous = video.duskClosing;
    video.duskError = null;
    video.duskActive = true;
    video.playsInline = true;
    const source = new URL(url, location.href);
    const adaptive = /[.](mpd|m3u8)$/i.test(source.pathname);
    const custom = Object.keys(fields).length > 0;
    const fail = code => { if (video.duskToken === token) video.duskError = code; };
    const read = async (uri, extras, signal) => {
        if (custom && new URL(uri).origin !== source.origin) { fail('HEADERS'); throw Error(); }
        const h = new Headers({...extras,...fields});
        const req = new Request(uri, {headers:h,signal,redirect:custom?'error':'follow'});
        for (const name in fields) if (req.headers.get(name) !== fields[name]) { fail('HEADERS'); throw Error(); }
        let cache,key;
        if (limit > 0) {
            if (!globalThis.caches || !crypto.subtle) { fail('CACHE'); throw Error(); }
            cache = await caches.open('dusk-media-v1');
            const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(JSON.stringify([uri,...h])));
            key = location.origin + '/dusk-media/' + [...new Uint8Array(hash)].join('-');
            const hit = await cache.match(key);
            if (hit) return hit;
        }
        const response = await fetch(req);
        if (!response.ok) throw Error();
        if (!cache || response.headers.get('cache-control')?.includes('no-store')) return response;
        const payload = await response.arrayBuffer();
        const stored = new Response(payload,{headers:{'content-type':response.headers.get('content-type')||'', 'content-length':String(payload.byteLength)}});
        if (payload.byteLength <= limit) {
            try {
                let total = payload.byteLength;
                for (const request of (await cache.keys()).reverse()) {
                    const entry = await cache.match(request);
                    total += Number(entry?.headers.get('content-length')||0);
                    if (total > limit) await cache.delete(request);
                }
                await cache.put(key,stored.clone());
            } catch (_) { fail('CACHE'); throw Error(); }
        }
        return stored;
    };
    video.duskPromise = (async () => {
        if (previous) await previous;
        if (video.duskToken !== token) return;
        if (adaptive) {
            const shaka = lib.default || lib;
            if (!globalThis.MediaSource || !shaka.Player.isBrowserSupported()) { fail(custom?'HEADERS':'FORMAT'); return; }
            const player = video.duskPlayer = new shaka.Player();
            await player.attach(video);
            if (video.duskToken !== token) return;
            const net = shaka.net.NetworkingEngine;
            net.registerScheme('dusk', (id,request) => {
                const abort = new AbortController();
                const uri = decodeURIComponent(id.slice(5));
                const task = request.duskRead(uri,request.headers,abort.signal).then(async response => ({
                    uri,originalUri:uri,data:await response.arrayBuffer(),headers:Object.fromEntries(response.headers),status:response.status
                }));
                return new shaka.util.AbortableOperation(task,async () => abort.abort());
            });
            player.getNetworkingEngine().registerRequestFilter((type,request) => {
                request.duskRead = read;
                request.uris = request.uris.map(uri => 'dusk:'+encodeURIComponent(new URL(uri,source).href));
            });
            player.addEventListener('error', e => { if (!video.duskError) fail(e.detail.category===1?'NETWORK':'DECODE'); });
            await player.load(source.href,0,source.pathname.endsWith('.mpd')?'application/dash+xml':'application/x-mpegurl');
        } else if (source.protocol === 'blob:' || !limit && !custom) {
            if (custom) { fail('HEADERS'); return; }
            video.src = source.href;
        } else {
            const abort = video.duskAbort = new AbortController();
            const blob = await (await read(source.href,{},abort.signal)).blob();
            if (video.duskToken === token) video.src = video.duskBlob = URL.createObjectURL(blob);
        }
    })().catch(e => { console.warn('媒体加载失败',e.code,e.category,e.message); if (!video.duskError) fail(e.category===4?'FORMAT':'NETWORK'); });
})()
""")
private fun control(v: JsAny, op: String, n: Double = 0.0): Unit = js("""
(() => {
    if (op === 'play') {
        const token = v.duskToken;
        v.duskPlay = true;
        v.duskPromise?.then(() => { if (v.duskPlay && v.duskToken === token && !v.duskError) v.play().catch(() => { if(v.duskToken===token && v.duskPlay) v.duskError='UNAVAILABLE'; }); });
    } else if (op === 'speed') v.playbackRate = n;
    else if (op === 'seek') v.currentTime = n;
    else {
        v.duskPlay=false;
        v.pause();
        if (op === 'stop') {
            v.duskToken = null;
            v.duskActive = false;
            v.duskError = null;
            v.duskAbort?.abort();
            if (v.duskPlayer) v.duskClosing = v.duskPlayer.destroy();
            v.duskPlayer = null;
            v.removeAttribute('src');
            v.load();
            if (v.duskBlob) URL.revokeObjectURL(v.duskBlob);
            v.duskBlob = null;
        }
    }
})()
""")
private fun status(v: JsAny): String = js("v.duskError || (!v.duskActive?'IDLE':v.error?(['','UNAVAILABLE','NETWORK','DECODE','FORMAT'][v.error.code]):v.ended?'ENDED':v.readyState>=2?'READY':'BUFFERING')")
private fun number(v: JsAny, k: String): Double = js("Number(v[k])")
internal class BrowserPlayer(private val config: DuskMediaConfig) : DuskPlayerEngine {
    val video = createVideo()
    override fun prepare(item: DuskMediaItem) {
        stop()
        val fields = headers()
        item.headers.forEach { (k,v) -> put(fields, k, v) }
        load(video, item.url, fields, config.cacheBytes.toDouble(), Shaka)
    }
    override fun play() = control(video, "play")
    override fun pause() = control(video, "pause")
    override fun stop() = control(video, "stop")
    override fun release() = stop()
    override fun setSpeed(rate: Float) = control(video, "speed", rate.toDouble())
    override fun seekTo(ms: Long) = control(video, "seek", ms / 1000.0)
    override fun snapshot(): DuskPlaybackSnapshot {
        val code = status(video)
        val error = DuskMediaError.entries.find { it.name == code }
        return DuskPlaybackSnapshot(if (error == null) DuskPlaybackState.valueOf(code) else DuskPlaybackState.ERROR,
            (number(video,"currentTime") * 1000).toLong(), number(video,"duration").takeIf { it.isFinite() }?.let { (it * 1000).toLong() },
            number(video,"playbackRate").toFloat(), number(video,"paused") == 0.0, error)
    }
}
