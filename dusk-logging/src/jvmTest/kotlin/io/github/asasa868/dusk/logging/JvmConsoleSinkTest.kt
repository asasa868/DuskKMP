package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.Dusk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 产生可从测试原始输出回读的桌面控制台标记。 */
class JvmConsoleSinkTest {
    @Test
    fun writesActualJvmConsole() = runTest {
        val runtime = Dusk.create { install(Logging, LoggingConfiguration(enabled = true, sink = JvmConsoleLogSink())) }

        runtime.service(Logging.key).info("DuskAlpha01", "JVM_CONSOLE_OK", mapOf("token" to "must-be-redacted"))

        assertEquals(listOf("logging"), runtime.snapshot().installedPlugins)
        runtime.close()
    }
}
