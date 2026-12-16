package io.github.asasa868.dusk.samples.android

import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.compose.runtime.Composable
import io.github.asasa868.dusk.compose.activity.DuskComposeActivity
import androidx.activity.viewModels
import androidx.lifecycle.SavedStateHandle
import io.github.asasa868.dusk.samples.compose.HostedApp
import io.github.asasa868.dusk.state.page.*
import kotlinx.coroutines.*

/** 只保存演示计数，重建后不重放网络请求和授权。 */
class ReaderModel(handle: SavedStateHandle) : DuskViewModel<Int, Unit>(
    handle, CoroutineScope(Dispatchers.Main.immediate), "reader", 0, object : StateCodec<Int> {
        override fun encode(state: Int) = state.toString()
        override fun decode(payload: String) = payload.toInt().also { require(it >= 0) }
    },
)

class MainActivity : DuskComposeActivity() {
    private val model by viewModels<ReaderModel>()
    @Composable override fun content() {
        val attempts = androidx.compose.runtime.remember { model.page.state.value }
        val emulator = Build.FINGERPRINT.contains("generic") || Build.MODEL.contains("sdk")
        val url = if (emulator) "http://10.0.2.2:18891" else "http://127.0.0.1:18891"
        Log.d("DuskPage", "恢复次数=$attempts")
        val fixture = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
            intent.getBooleanExtra("readerFixture", false)
        val readerBase = if (fixture) "http://127.0.0.1:18909/" else "https://www.wanandroid.com/"
        io.github.asasa868.dusk.samples.compose.SampleApp(readerBase, initialReader = fixture) {
            HostedApp(baseUrl = url, attempts = attempts, saveAttempts = { model.page.setState(it) })
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        if (model.page.saveState()) Log.d("DuskPage", "保存次数=" + model.page.state.value)
        super.onSaveInstanceState(outState)
    }
}
