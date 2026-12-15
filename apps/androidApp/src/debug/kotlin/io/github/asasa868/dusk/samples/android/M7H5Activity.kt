/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 13:00"
 * @version 0.1.0-alpha01
 * @description 调试用 H5 目的地活动，验证可信桥触发页面跳转与结果回传。
 */
package io.github.asasa868.dusk.samples.android

import android.util.Log
import androidx.compose.runtime.Composable
import io.github.asasa868.dusk.compose.activity.DuskComposeActivity
import io.github.asasa868.dusk.samples.compose.M7H5Probe

class M7H5Activity : DuskComposeActivity() {
    companion object {
        @Volatile var done: Boolean = false
        fun reset() { done = false }
    }

    @Composable override fun content() {
        M7H5Probe(
            log = { Log.i("DuskM7", it) },
            onComplete = { done = true },
        )
    }
}
