package io.github.asasa868.dusk.samples.android

import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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

class MainActivity : ComponentActivity() {
    private val model by viewModels<ReaderModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val attempts = model.page.state.value
        val emulator = Build.FINGERPRINT.contains("generic") || Build.MODEL.contains("sdk")
        val url = if (emulator) "http://10.0.2.2:18891" else "http://127.0.0.1:18891"
        Log.d("DuskPage", "恢复次数=$attempts")
        setContent {
            HostedApp(baseUrl = url, attempts = attempts, saveAttempts = { model.page.setState(it) })
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        if (model.page.saveState()) Log.d("DuskPage", "保存次数=" + model.page.state.value)
        super.onSaveInstanceState(outState)
    }
}
