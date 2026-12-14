/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:38"
 * @version 0.1.0-alpha01
 * @description 设备验收入口只在调试构建中登记。
 */
package io.github.asasa868.dusk.samples.android

import androidx.compose.runtime.Composable
import io.github.asasa868.dusk.compose.activity.*
import io.github.asasa868.dusk.samples.compose.HostJourney
import java.util.concurrent.CopyOnWriteArrayList

class JourneyActivity : DuskComposeActivity() {
    val records = CopyOnWriteArrayList<String>()
    @Composable override fun content() {
        checkNotNull(LocalDuskBridges.current)
        HostJourney(true) {
            records.add(it)
            android.util.Log.i("DuskM4", it)
        }
    }
}
