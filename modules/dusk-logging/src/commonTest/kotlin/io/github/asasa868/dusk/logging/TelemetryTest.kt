package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.ResourceOwnership
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 验证隐私同意是显式的、撤销后无回放，且输出只含审查过的事件字段。 */
class TelemetryTest {
    private class RecordingSink : TelemetrySink {
        val events = mutableListOf<TelemetryEvent>()
        var closes = 0
        override fun emit(event: TelemetryEvent) { events += event }
        override suspend fun close() { closes++ }
    }

    @Test
    fun consentDefaultsOffAndRevocationDiscardsWithoutBackfill() = runTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Telemetry, TelemetryConfiguration(sink = sink, sensitiveValues = setOf("secret-value")))
        }
        val telemetry = runtime.service(Telemetry.key)
        assertFalse(telemetry.hasConsent)
        telemetry.track("article.open", mapOf("id" to "1"))
        assertTrue(sink.events.isEmpty())
        telemetry.setConsent(true)
        telemetry.track("article.open", mapOf("id" to "secret-value"))
        assertEquals("[已脱敏]", sink.events.single().properties["id"])
        telemetry.setConsent(false)
        telemetry.track("article.open", mapOf("id" to "2"))
        telemetry.setConsent(true)
        assertEquals(1, sink.events.size)
        assertFailsWith<IllegalArgumentException> { telemetry.track("unsafe", mapOf("accessToken" to "hidden")) }
        runtime.close()
        assertEquals(0, sink.closes)
    }

    @Test
    fun concurrentlySubmittedEventsStayIndependentAndOwnedSinkClosesOnce() = runTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Telemetry, TelemetryConfiguration(consent = true, sink = sink, sinkOwnership = ResourceOwnership.OWNED))
        }
        val telemetry = runtime.service(Telemetry.key)
        (1..50).map { index -> async { telemetry.track("item.view", mapOf("id" to index.toString())) } }.awaitAll()
        assertEquals((1..50).map { it.toString() }.toSet(), sink.events.map { it.properties["id"] }.toSet())
        runtime.close()
        runtime.close()
        assertEquals(1, sink.closes)
        assertFalse(telemetry.hasConsent)
        assertFailsWith<IllegalStateException> { telemetry.track("item.view") }
    }

    @Test
    fun noSinkAndDisabledConfigurationNeverBecomeConsented() = runTest {
        for (configuration in listOf(
            TelemetryConfiguration(consent = true),
            TelemetryConfiguration(consent = true, enabled = false, sink = RecordingSink()),
        )) {
            val runtime = Dusk.create { install(Telemetry, configuration) }
            val telemetry = runtime.service(Telemetry.key)
            telemetry.setConsent(true)
            assertFalse(telemetry.hasConsent)
            telemetry.track("explicit.event")
            runtime.close()
        }
    }

    @Test
    fun mutableRedactionConfigurationIsFrozenAtInstallation() = runTest {
        val sensitiveKeys = mutableSetOf("memberNumber")
        val sensitiveValues = mutableSetOf("private-value")
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Telemetry, TelemetryConfiguration(
                consent = true,
                sink = sink,
                sensitiveKeys = sensitiveKeys,
                sensitiveValues = sensitiveValues,
            ))
            sensitiveKeys.clear()
            sensitiveValues.clear()
            sensitiveKeys += "replacementField"
            sensitiveValues += "replacement-value"
        }
        val telemetry = runtime.service(Telemetry.key)

        telemetry.track("profile.view", mapOf("id" to "private-value"))

        assertEquals("[已脱敏]", sink.events.single().properties["id"])
        assertFailsWith<IllegalArgumentException> {
            telemetry.track("profile.view", mapOf("memberNumber" to "123"))
        }
        runtime.close()
    }

    @Test
    fun sinkFailurePropagatesWithoutBufferingOrDisablingLaterEvents() = runTest {
        val events = mutableListOf<TelemetryEvent>()
        var failNextEmit = true
        val sink = object : TelemetrySink {
            override fun emit(event: TelemetryEvent) {
                if (failNextEmit) {
                    failNextEmit = false
                    error("遥测输出故障")
                }
                events += event
            }

            override suspend fun close() {}
        }
        val runtime = Dusk.create {
            install(Telemetry, TelemetryConfiguration(consent = true, sink = sink))
        }
        val telemetry = runtime.service(Telemetry.key)

        assertFailsWith<IllegalStateException> { telemetry.track("item.view", mapOf("id" to "failed")) }
        assertTrue(events.isEmpty())
        telemetry.track("item.view", mapOf("id" to "succeeded"))

        assertEquals(listOf("succeeded"), events.map { it.properties["id"] })
        runtime.close()
    }
}

