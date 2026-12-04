package io.github.asasa868.dusk.samples.android

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.logging.AndroidLogSink
import io.github.asasa868.dusk.logging.LogEvent
import io.github.asasa868.dusk.logging.LogSink
import io.github.asasa868.dusk.logging.Logging
import io.github.asasa868.dusk.logging.LoggingConfiguration
import kotlinx.coroutines.runBlocking

/** 直接执行真实系统日志输出，无需界面操作或额外测试运行器依赖。 */
class LogSinkInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        val result = Bundle()
        try {
            runBlocking {
                val platform = AndroidLogSink()
                var deliveries = 0
                val sink = object : LogSink {
                    override fun emit(event: LogEvent) {
                        check(!event.toString().contains("android-secret-value"))
                        check(event.fields["aUtHoRiZaTiOn"] == "[已脱敏]")
                        deliveries++
                        platform.emit(event)
                    }
                    override suspend fun close() { platform.close() }
                }
                val runtime = Dusk.create { install(Logging, LoggingConfiguration(enabled = true, sink = sink)) }
                try {
                    runtime.service(Logging.key).info("DuskAlpha01", "ANDROID_CONSOLE_OK", mapOf("aUtHoRiZaTiOn" to "Bearer android-secret-value"))
                    check(deliveries == 1)
                } finally {
                    runtime.close()
                    sink.close()
                }
            }
            result.putString("stream", "ANDROID_CONSOLE_ASSERTIONS_PASSED")
            finish(Activity.RESULT_OK, result)
        } catch (failure: Throwable) {
            result.putString("stream", "ANDROID_CONSOLE_ASSERTIONS_FAILED: " + failure::class.simpleName)
            finish(Activity.RESULT_CANCELED, result)
        }
    }
}
