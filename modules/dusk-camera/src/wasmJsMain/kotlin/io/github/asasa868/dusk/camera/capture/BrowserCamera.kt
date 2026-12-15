/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 在安全上下文分开申请视频与音频轨道，录制结束后释放麦克风。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.camera.capture

import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.camera.analyzer.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.BrowserFileAccess
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private fun videoElement(): JsAny = js("document.createElement('video')")
private fun perform(v: JsAny, op: String, arg: String, x: Double, y: Double, done: (JsAny?,String,Double) -> Unit): Unit = js("""
(async () => {
    const token = v.duskToken;
    const missing = () => done(null,'unsupported',0);
    const track = v.srcObject?.getVideoTracks()[0];
    const caps = track?.getCapabilities?.() || {};
    try {
        if (op==='start'||op==='lens') {
            if (!isSecureContext || !navigator.mediaDevices) return done(null,'UNAVAILABLE',0);
            const facingMode=op==='lens'?{exact:arg}:{ideal:arg};
            const stream=await navigator.mediaDevices.getUserMedia({video:{width:x,height:y,facingMode}});
            if (token!==v.duskToken) { stream.getTracks().forEach(t=>t.stop()); return done(null,'CLOSED',0); }
            v.srcObject?.getTracks().forEach(t=>t.stop()); v.srcObject=stream;
            v.playsInline=true; v.muted=true; await v.play();
        } else if (op==='photo') {
            const canvas=document.createElement('canvas');
            canvas.width=v.videoWidth; canvas.height=v.videoHeight;
            canvas.getContext('2d').drawImage(v,0,0);
            const blob=await new Promise(r=>canvas.toBlob(r,'image/jpeg',0.95));
            if (!blob) throw Error();
            return done(blob,blob.type,0);
        } else if (op==='record') {
            if (!window.MediaRecorder) return missing();
            const stream=new MediaStream([track]);
            if (arg==='audio') {
                const mic=await navigator.mediaDevices.getUserMedia({audio:true});
                if (token!==v.duskToken) { mic.getTracks().forEach(t=>t.stop()); return done(null,'CLOSED',0); }
                v.mic=mic; stream.addTrack(mic.getAudioTracks()[0]);
            }
            const recorder=v.recorder=new MediaRecorder(stream);
            const chunks=[];
            recorder.ondataavailable=e=>{ if (e.data.size) chunks.push(e.data); };
            v.result=new Promise(resolve=>{
                recorder.onstop=()=>resolve(new Blob(chunks,{type:recorder.mimeType}));
                recorder.onerror=()=>resolve(null);
            });
            recorder.start(250); v.begin=performance.now();
        } else if (op==='finish') {
            v.recorder.stop(); const blob=await v.result;
            v.mic?.getTracks().forEach(t=>t.stop()); v.mic=null; v.recorder=null; v.result=null;
            if (!blob?.size) throw Error();
            return done(blob,blob.type,performance.now()-v.begin);
        } else {
            let constraint;
            if (op==='flash' && caps.torch && arg!=='AUTO') constraint={torch:arg==='ON'};
            if (op==='zoom' && caps.zoom && x>=caps.zoom.min && x<=caps.zoom.max) constraint={zoom:x};
            if (op==='focus' && caps.pointsOfInterest && caps.focusMode?.includes('single-shot')) {
                const scale=Math.min(v.clientWidth/v.videoWidth,v.clientHeight/v.videoHeight);
                const u=(x-.5)*v.clientWidth/(scale*v.videoWidth)+.5, w=(y-.5)*v.clientHeight/(scale*v.videoHeight)+.5;
                if (!(u>=0&&u<=1&&w>=0&&w<=1)) return missing();
                constraint={pointsOfInterest:[{x:u,y:w}],focusMode:'single-shot'};
            }
            if (!constraint) return missing();
            await track.applyConstraints({advanced:[constraint]});
            const settings=track.getSettings();
            if (op==='zoom' && settings.zoom!==x || op==='flash' && settings.torch!==constraint.torch) return missing();
        }
        done(null,'ok',0);
    } catch (e) {
        if (op==='record'||op==='finish') v.mic?.getTracks().forEach(t=>t.stop());
        if (e.name==='OverconstrainedError'||op==='lens'&&e.name==='NotFoundError') return missing();
        done(null,e.name==='NotAllowedError'?'DENIED':e.name==='NotReadableError'?'BUSY':'UNAVAILABLE',0);
    }
})()
""")
private fun shutdown(v: JsAny, all: Boolean): Unit = js("""
(() => {
    v.duskToken={};
    if (v.recorder?.state==='recording') v.recorder.stop();
    v.mic?.getTracks().forEach(t=>t.stop()); v.mic=null; v.recorder=null; v.result=null;
    if (all) { v.srcObject?.getTracks().forEach(t=>t.stop()); v.srcObject=null; }
})()
""")
private fun sample(v: JsAny, callback: (String,Int,Int) -> Unit): Unit = js("""
(() => {
    if (v.readyState<2) return;
    const c=v.duskCanvas ||= document.createElement('canvas');
    c.width=v.videoWidth; c.height=v.videoHeight;
    const ctx=c.getContext('2d',{willReadFrequently:true}); ctx.drawImage(v,0,0);
    const bytes=ctx.getImageData(0,0,c.width,c.height).data;
    const parts=[];
    for (let i=0;i<bytes.length;i+=8192) parts.push(String.fromCharCode(...bytes.subarray(i,i+8192)));
    callback(parts.join(''),c.width,c.height);
})()
""")
internal actual fun createEngine(config: DuskCameraConfig): DuskCameraEngine = BrowserCamera(config)
internal class BrowserCamera(private val config: DuskCameraConfig) : DuskCameraEngine() {
    val video = videoElement()
    private val files = BrowserFileAccess("capture")
    private var reader: Job? = null
    private data class Result(val blob: JsAny?, val code: String, val elapsed: Long)
    private suspend fun call(op: String, arg: String = "", x: Float = 0f, y: Float = 0f): Result = suspendCancellableCoroutine { c ->
        perform(video,op,arg,x.toDouble(),y.toDouble()) { blob,code,elapsed ->
            val error = DuskCameraError.entries.find { it.name == code }
            if (error != null) c.resumeWithException(DuskCameraException(error)) else c.resume(Result(blob,code,elapsed.toLong()))
        }
    }
    private fun DuskLens.mode() = if (this == DuskLens.FRONT) "user" else "environment"
    override suspend fun start() {
        call("start",config.lens.mode(),config.width.toFloat(),config.height.toFloat())
        reader = CoroutineScope(Dispatchers.Default).launch {
            while (isActive) {
                if (frames.analyzer != null) sample(video) { data,w,h ->
                    frames.offer(DuskFrame(ByteArray(data.length) { data[it].code.toByte() },w,h,FrameFormat.RGBA,0))
                }
                delay(100)
            }
        }
    }
    private fun Result.outcome(op: String) = if (code == "ok") Outcome.Value(Unit) else unavailable(op)
    override suspend fun lens(value: DuskLens) = call("lens",value.mode(),config.width.toFloat(),config.height.toFloat()).outcome("lens")
    override suspend fun flash(value: DuskFlashMode) = call("flash",value.name).outcome("flash")
    override suspend fun zoom(value: Float) = call("zoom",x = value).outcome("zoom")
    override suspend fun focus(x: Float,y: Float) = call("focus",x=x,y=y).outcome("focus")
    override suspend fun photo() = call("photo").let { DuskCaptureResult.Photo(files.selected(checkNotNull(it.blob)),it.code) }
    override suspend fun record(audio: Boolean) = call("record",if (audio) "audio" else "").outcome("record")
    override suspend fun finish() = call("finish").let { DuskCaptureResult.Video(files.selected(checkNotNull(it.blob)),it.elapsed,it.code) }
    override fun cancel() = shutdown(video,false)
    override fun stop() { reader?.cancel(); shutdown(video,true) }
}
