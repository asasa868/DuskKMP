/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 验证权限分离、控制边界、录制取消和异常帧回收。
 */
package io.github.asasa868.dusk.camera

import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.camera.capture.*
import io.github.asasa868.dusk.camera.analyzer.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.system.*
import kotlinx.coroutines.test.*
import kotlin.test.*

private class Capture : DuskCameraEngine() {
    var recording = false
    override suspend fun start() = Unit
    override fun stop() { cancel() }
    override suspend fun photo(): DuskCaptureResult.Photo = error("没有相片")
    override suspend fun record(audio: Boolean): Outcome<Unit> { recording = true; return Outcome.Value(Unit) }
    override suspend fun finish(): DuskCaptureResult.Video = error("未完成")
    override fun cancel() { recording = false }
}
private class Permissions : PermissionRequester() {
    val requests = mutableListOf<Permission>()
    override suspend fun request(key: Permission): PermissionStatus {
        requests.add(key)
        return if (key == Permission.CAMERA) PermissionStatus.GRANTED else PermissionStatus.DENIED
    }
}
class CameraContractTest {
    @Test fun permissions() = runTest {
        val requests = Permissions()
        val camera = DuskCamera(DuskCameraConfig(audio = true),Capture())
        camera.startWithPermission(requests)
        assertEquals(listOf(Permission.CAMERA),requests.requests)
        assertEquals("microphone_denied",assertIs<Outcome.Failure>(camera.startRecording()).failure.code)
        assertEquals(listOf(Permission.CAMERA,Permission.MICROPHONE),requests.requests)
        assertEquals(DuskCameraState.READY,camera.state.value)
        camera.release()
        assertEquals(DuskCameraState.CLOSED,camera.state.value)
        assertIs<Outcome.Failure>(camera.startWithPermission(requests))
    }
    @Test fun controls() = runTest {
        val camera = DuskCamera(DuskCameraConfig(),Capture())
        camera.startWithPermission(Permissions())
        assertIs<Outcome.Unsupported>(camera.setZoom(Float.NaN))
        assertIs<Outcome.Unsupported>(camera.focus(-1f,0f))
        assertIs<Outcome.Unsupported>(camera.setLens(DuskLens.FRONT))
        assertIs<Outcome.Unsupported>(camera.setFlash(DuskFlashMode.AUTO))
        camera.release()
    }
    @Test fun cancelRecording() = runTest {
        val capture = Capture()
        val camera = DuskCamera(DuskCameraConfig(),capture)
        camera.startWithPermission(Permissions())
        camera.startRecording()
        assertTrue(capture.recording)
        assertIs<Outcome.Failure>(camera.takePhoto())
        camera.stop()
        assertFalse(capture.recording)
        assertEquals(DuskCameraState.IDLE,camera.state.value)
        camera.release()
    }
    @Test fun latestFrame() = runTest {
        val bytes = DuskYuvPacker.pack(2,2,listOf(DuskYuvPacker.Plane(byteArrayOf(1,2,0,3,4),3,1),
            DuskYuvPacker.Plane(byteArrayOf(5,0),2,2),DuskYuvPacker.Plane(byteArrayOf(6,0),2,2)))
        assertContentEquals(byteArrayOf(1,2,3,4,5,6),bytes)
        val queue = LatestFrame(StandardTestDispatcher(testScheduler))
        var recycled = 0
        var last = -1
        queue.analyzer = DuskFrameAnalyzer { last = it.rotation; error("分析失败") }
        repeat(3) { queue.offer(DuskFrame(bytes,2,2,FrameFormat.I420,90*it) { recycled++ }) }
        testScheduler.runCurrent()
        queue.close()
        assertEquals(180,last)
        assertEquals(3,recycled)
    }
}
