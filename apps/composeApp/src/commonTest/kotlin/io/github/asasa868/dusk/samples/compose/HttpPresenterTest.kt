package io.github.asasa868.dusk.samples.compose

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.FailureCategory
import io.github.asasa868.dusk.logging.LogEvent
import io.github.asasa868.dusk.logging.LogSink
import io.github.asasa868.dusk.logging.Logging
import io.github.asasa868.dusk.logging.LoggingConfiguration
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration
import io.github.asasa868.dusk.state.LoadState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

internal expect fun integrationFixtureUrl(): String

private class RecordingSink : LogSink {
    val events = MutableStateFlow<List<LogEvent>>(emptyList())
    override fun emit(event: LogEvent) { events.update { it + event } }
    override suspend fun close() {}
}

private fun integrationTest(block: suspend CoroutineScope.() -> Unit): TestResult = runTest {
    withContext(Dispatchers.Default, block)
}

/** 页面状态使用真实引擎和可控服务，校验关联日志、失败恢复与取消链路。 */
class HttpPresenterTest {
    @Test
    fun realSuccessPublishesPageAndExactlyOneSafeEndLog() = integrationTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink))
            install(Network, NetworkConfiguration(integrationFixtureUrl(), allowInsecureHttp = true))
        }
        val presenter = DemoPresenter(this, ProfileRepository(runtime.service(Network.key), runtime.service(Logging.key)))
        try {
            presenter.dispatch(DemoAction.Load)
            val state = withTimeout(5_000) { presenter.state.first { it.request is LoadState.Success } }
            assertEquals(Profile("demo", "林远"), assertIs<LoadState.Success<Profile>>(state.request).value)
            val log = sink.events.value.single()
            assertEquals("success", log.fields["outcome"])
            assertEquals("profile-1", log.fields["correlationId"])
            assertTrue(log.fields["elapsedMillis"]!!.toLong() >= 0)
            for (secret in listOf("displayName", "林远", "Authorization", "scenario=")) assertFalse(log.toString().contains(secret))
        } finally { presenter.close(); runtime.close() }
    }

    @Test
    fun realFailureThenRetryPublishesSuccessWithoutPreviousError() = integrationTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink))
            install(Network, NetworkConfiguration(integrationFixtureUrl(), allowInsecureHttp = true))
        }
        val presenter = DemoPresenter(this, ProfileRepository(runtime.service(Network.key), runtime.service(Logging.key)))
        try {
            presenter.dispatch(DemoAction.Fail)
            val failed = withTimeout(5_000) { presenter.state.first { it.request is LoadState.Failure } }
            assertEquals(FailureCategory.HTTP, assertIs<LoadState.Failure>(failed.request).error.category)
            presenter.dispatch(DemoAction.Retry)
            val successful = withTimeout(5_000) { presenter.state.first { it.request is LoadState.Success } }
            assertEquals(2, successful.attempts)
            assertEquals("demo", assertIs<LoadState.Success<Profile>>(successful.request).value.id)
            assertEquals(listOf("failure", "success"), sink.events.value.map { it.fields["outcome"] })
            assertEquals(2, sink.events.value.map { it.fields["correlationId"] }.distinct().size)
        } finally { presenter.close(); runtime.close() }
    }

    @Test
    fun realSlowCancellationPublishesCancelledWithoutFailureLog() = integrationTest {
        val sink = RecordingSink()
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true, sink = sink))
            install(Network, NetworkConfiguration(integrationFixtureUrl(), allowInsecureHttp = true))
        }
        val network = runtime.service(Network.key)
        val presenter = DemoPresenter(this, ProfileRepository(network, runtime.service(Logging.key)))
        try {
            presenter.dispatch(DemoAction.Slow)
            withTimeout(5_000) { while (network.activeRequests == 0) delay(10) }
            delay(100)
            presenter.dispatch(DemoAction.Cancel)
            withTimeout(5_000) { presenter.state.first { it.request == LoadState.Cancelled } }
            val events = withTimeout(5_000) { sink.events.first { it.isNotEmpty() } }
            assertEquals("cancelled", events.single().fields["outcome"])
            assertFalse(events.any { it.fields["outcome"] == "failure" })
            withTimeout(5_000) { while (network.activeRequests != 0) delay(10) }
        } finally { presenter.close(); runtime.close() }
    }
}
