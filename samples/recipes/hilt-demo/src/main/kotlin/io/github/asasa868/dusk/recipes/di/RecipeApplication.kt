/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 通过应用组件注入分发器，启动页面时触发两个本地渠道。
 */
package io.github.asasa868.dusk.recipes.di

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.widget.TextView
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class RecipeApplication : Application() {
    @Inject lateinit var registry: AnalyticsRegistry
    @Inject lateinit var counter: CounterSink
}

class RecipeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as RecipeApplication
        app.registry.track("open_recipe")
        setContentView(TextView(this).apply {
            text = app.registry.sinkNames.joinToString("、") + " · " + app.counter.total
        })
    }
}
