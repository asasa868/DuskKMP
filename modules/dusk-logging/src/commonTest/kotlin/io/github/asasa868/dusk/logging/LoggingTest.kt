@file:OptIn(kotlin.time.ExperimentalTime::class)

package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.DuskEnvironment
import io.github.asasa868.dusk.core.DuskInitializationException
import io.github.asasa868.dusk.core.DuskDiagnostic
import io.github.asasa868.dusk.core.DuskPhase
import io.github.asasa868.dusk.core.ResourceOwnership
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource

/** 验证所有输出端之前的过滤、脱敏、注入时间和资源所有权。 */
class LoggingTest {
    private class RecordingSink : LogSink {
        val events = mutableListOf<LogEvent>()
        var closes = 0
        override fun emit(event: LogEvent) { events += event }
        override suspend fun close() { closes++ }
    }

    @Test
    fun defaultDiagnosticsOnlyExposeWhitelistAndIgnoreThrowableChainQueriesAndSnapshot() = runTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink))
        }
        val failure = IllegalStateException("异常消息-secret", IllegalArgumentException("嵌套原因-secret"))

        runtime.service(Logging.key).diagnostic(
            DuskDiagnostic("state", "loaded", DuskPhase.READY, "request-7"), failure,
            mapOf("query" to "?unknown=查询-secret", "configuration" to "配置-secret", "snapshot" to runtime.snapshot().toString()),
        )

        val event = sink.events.single()
        assertEquals(setOf("category", "code", "phase", "correlationId"), event.fields.keys)
        assertEquals("request-7", event.fields["correlationId"])
        listOf("异常消息-secret", "嵌套原因-secret", "查询-secret", "配置-secret", "installedPlugins").forEach {
            assertFalse(event.toString().contains(it), it)
        }
        runtime.close()
    }

    @Test
    fun defaultDiagnosticsKeepOutputBoundedWhenDetailsAreLarge() = runTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink))
        }
        val details = (0 until 128).associate { index -> "debugField$index" to "debug-value-$index" }

        runtime.service(Logging.key).diagnostic(
            DuskDiagnostic("state", "loaded", DuskPhase.READY),
            details = details,
        )

        val event = sink.events.single()
        assertEquals(setOf("category", "code", "phase"), event.fields.keys)
        assertEquals(3, event.fields.size)
        assertFalse(event.toString().contains("debug-value-"))
        runtime.close()
    }

    @Test
    fun explicitlyTrustedDiagnosticsStillRedactBeforeCustomSink() = runTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink, trustedDiagnostics = true, sensitiveValues = setOf("nested-value")))
        }

        runtime.service(Logging.key).diagnostic(
            DuskDiagnostic("state", "failed", DuskPhase.READY),
            IllegalStateException("aUtHoRiZaTiOn: Bearer header-value", IllegalArgumentException("nested-value")),
            mapOf("cOoKiE" to "cookie-value", "url" to "/path?token=query-value&other=1"),
        )

        val event = sink.events.single()
        listOf("header-value", "nested-value", "cookie-value", "query-value").forEach {
            assertFalse(event.toString().contains(it), it)
        }
        assertEquals(REDACTED, event.fields["cOoKiE"])
        assertTrue(event.fields.containsKey("failure"))
        runtime.close()
    }

    @Test
    fun loggingIsOptionalAndDisabledByDefault() = runTest {
        val absent = Dusk.create()
        assertTrue(absent.snapshot().installedPlugins.isEmpty())
        assertFailsWith<IllegalStateException> { absent.service(Logging.key) }
        absent.close()
        val sink = RecordingSink()
        val runtime = Dusk.create { install(Logging, LoggingConfiguration(sink = sink)) }

        runtime.service(Logging.key).info("sample", "不能输出")
        runtime.close()

        assertTrue(sink.events.isEmpty())
        assertEquals(0, sink.closes)
    }

    @Test
    fun minimumLevelFiltersBeforeReadingClockOrCallingSink() = runTest {
        var reads = 0
        val clock = object : Clock {
            override fun now(): Instant { reads++; return Instant.fromEpochMilliseconds(0) }
        }
        val sink = RecordingSink()
        val runtime = Dusk.create(DuskEnvironment(clock = clock)) {
            install(Logging, LoggingConfiguration(enabled = true, minimumLevel = LogLevel.WARN, sink = sink))
        }
        val logger = runtime.service(Logging.key)

        logger.info("sample", "过滤")
        logger.log(LogLevel.ERROR, "sample", "输出")

        assertEquals(1, reads)
        assertEquals(listOf("输出"), sink.events.map { it.message })
        runtime.close()
    }

    @Test
    fun wallClockMonotonicTimeAndCorrelationFieldsAreInjectable() = runTest {
        val timestamp = Instant.parse("2026-12-04T00:00:00Z")
        val clock = object : Clock { override fun now(): Instant = timestamp }
        val source = TestTimeSource()
        val sink = RecordingSink()
        val runtime = Dusk.create(DuskEnvironment(clock = clock, timeSource = source)) {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink))
        }
        source += 15.milliseconds

        runtime.service(Logging.key).info("sample", "加载完成", mapOf("requestId" to "request-1"))

        val event = sink.events.single()
        assertEquals(timestamp, event.timestamp)
        assertEquals(15.milliseconds, event.uptime)
        assertEquals("request-1", event.fields["requestId"])
        runtime.close()
    }

    @Test
    fun sensitiveHeadersFieldsQueriesAndBearerTokensAreRedactedBeforeSink() = runTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink, sensitiveValues = setOf("tag-value")))
        }
        val message = "Authorization: Bearer header-value\npassword=\"password value\"\n/path?token=query-value&ok=1\nBearer bearer-value"

        runtime.service(Logging.key).info("tag-value", message, mapOf(
            "Authorization" to "field-value", "refresh_token" to "refresh-value", "apiKey" to "key-value",
            "safe" to "Cookie: session=cookie-value; extra=other-value", "requestId" to "request-2",
        ))

        val rendered = sink.events.single().toString()
        listOf("tag-value", "header-value", "password value", "query-value", "bearer-value", "field-value", "refresh-value", "key-value", "cookie-value", "other-value")
            .forEach { assertFalse(rendered.contains(it), it) }
        assertTrue(rendered.contains("request-2"))
        assertTrue(rendered.contains("已脱敏"))
        runtime.close()
    }

    @Test
    fun customSensitiveConfigurationIsFrozenBeforeHostMutations() = runTest {
        val keys = mutableSetOf("session")
        val values = mutableSetOf("private-value")
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink, sensitiveKeys = keys, sensitiveValues = values))
            keys.clear()
            values.clear()
        }

        runtime.service(Logging.key).info("sample", "private-value", mapOf("session" to "hidden"))

        assertEquals(REDACTED, sink.events.single().message)
        assertEquals(REDACTED, sink.events.single().fields["session"])
        assertFalse(runtime.snapshot().toString().contains("private-value"))
        runtime.close()
    }

    @Test
    fun invalidRedactionConfigurationFailsBeforeResourceInstallation() = runTest {
        val sink = RecordingSink()

        assertFailsWith<DuskInitializationException> {
            Dusk.create { install(Logging, LoggingConfiguration(sink = sink, sensitiveValues = setOf(""))) }
        }

        assertTrue(sink.events.isEmpty())
        assertEquals(0, sink.closes)
    }

    @Test
    fun ownedSinkClosesOnceAndCapturedLoggerRejectsLateEvents() = runTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink, sinkOwnership = ResourceOwnership.OWNED))
        }
        val logger = runtime.service(Logging.key)

        List(10) { async { runtime.close() } }.awaitAll()

        assertEquals(1, sink.closes)
        assertFailsWith<IllegalStateException> { logger.info("late", "关闭后事件") }
    }

    @Test
    fun borrowedSinkRemainsUsableAfterRuntimeClose() = runTest {
        val sink = RecordingSink()
        val runtime = Dusk.create { install(Logging, LoggingConfiguration(enabled = true, sink = sink)) }
        val logger = runtime.service(Logging.key)
        logger.info("sample", "借用")

        runtime.close()
        sink.emit(sink.events.single())

        assertEquals(2, sink.events.size)
        assertEquals(0, sink.closes)
        sink.close()
    }

    @Test
    fun failingSinkDoesNotLeaveLoggerBusyAndFailureIsObservable() = runTest {
        val sink = object : LogSink {
            override fun emit(event: LogEvent) { error("输出故障") }
            override suspend fun close() {}
        }
        val runtime = Dusk.create { install(Logging, LoggingConfiguration(enabled = true, sink = sink)) }

        assertFailsWith<IllegalStateException> { runtime.service(Logging.key).info("sample", "输出") }

        runtime.close()
    }

    @Test
    fun twoRuntimesDoNotShareLoggingConfigurationOrEvents() = runTest {
        val firstSink = RecordingSink()
        val secondSink = RecordingSink()
        val first = Dusk.create { install(Logging, LoggingConfiguration(enabled = true, sink = firstSink)) }
        val second = Dusk.create { install(Logging, LoggingConfiguration(sink = secondSink)) }

        first.service(Logging.key).info("first", "仅第一实例")
        second.service(Logging.key).info("second", "禁止输出")
        first.close()
        second.service(Logging.key).info("second", "仍然禁用")

        assertEquals(1, firstSink.events.size)
        assertTrue(secondSink.events.isEmpty())
        second.close()
    }
}
