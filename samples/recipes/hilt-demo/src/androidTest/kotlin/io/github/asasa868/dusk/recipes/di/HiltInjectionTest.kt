/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 从真实应用组件取出集合，核验两条渠道的实际副作用。
 */
package io.github.asasa868.dusk.recipes.di

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class HiltInjectionTest {
    @Test fun generatedGraphDeliversToBothSinks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as RecipeApplication
        val previous = app.counter.total
        val event = "probe_" + System.nanoTime()
        assertEquals(listOf("counter", "preferences"), app.registry.sinkNames)
        app.registry.track(event)
        assertEquals(previous + 1, app.counter.total)
        assertEquals(event, app.getSharedPreferences("recipes", Context.MODE_PRIVATE).getString("last_event", null))
    }
}
