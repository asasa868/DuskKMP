package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.Dusk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 在真实无界面浏览器测试中验证控制台输出端可执行。 */
class BrowserConsoleSinkTest {
    @Test
    fun writesActualBrowserConsole() = runTest {
        val runtime = Dusk.create { install(Logging, LoggingConfiguration(enabled = true, sink = BrowserConsoleLogSink())) }

        runtime.service(Logging.key).info("DuskAlpha01", "BROWSER_CONSOLE_OK", mapOf("token" to "must-be-redacted"))

        assertEquals(listOf("logging"), runtime.snapshot().installedPlugins)
        runtime.close()
    }
}
