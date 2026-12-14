package io.github.asasa868.dusk.samples.android

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import io.github.asasa868.dusk.core.system.*

/** 仅调试构建使用，注册结果回调必须早于活动启动。 */
class ProbeActivity : FragmentActivity() {
    val permissions = AndroidPermissionRequester(this)
    lateinit var pages: AndroidPageLauncher
    lateinit var events: AndroidAppEvents
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        events = AndroidAppEvents(application) { it is ResultActivity }
        pages = AndroidPageLauncher(this, events, mapOf("echo" to ResultActivity::class.java))
    }
}

class ResultActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_OK, Intent().putExtra("dusk.result", intent.getStringExtra("dusk.input")))
        finish()
    }
}
