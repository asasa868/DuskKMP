package io.github.asasa868.dusk.samples.compose

import io.github.asasa868.dusk.logging.DuskLogger
import io.github.asasa868.dusk.network.DuskNetwork
import io.github.asasa868.dusk.network.NetworkException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

/** 真实网络仓库；每次请求只输出一条安全结束日志，取消与普通失败分开记录。 */
internal class ProfileRepository(private val network: DuskNetwork, private val logger: DuskLogger) {
    private val counterLock = Mutex()
    private var sequence = 0L

    /** 使用可控服务场景，不记录地址参数、凭据或响应正文。 */
    suspend fun load(scenario: String): Profile {
        val id = counterLock.withLock { "profile-" + (++sequence) }
        val started = TimeSource.Monotonic.markNow()
        var outcome = "success"
        var category = "none"
        try {
            return network.get("/v1/profiles/demo", Profile.serializer(), id) { url.parameters.append("scenario", scenario) }
        } catch (cancelled: CancellationException) {
            outcome = "cancelled"
            throw cancelled
        } catch (error: NetworkException) {
            outcome = "failure"
            category = error.failure.category.name
            throw error
        } catch (error: Throwable) {
            outcome = "failure"
            category = "UNKNOWN"
            throw error
        } finally {
            logger.info("demo.request", "请求结束", mapOf(
                "correlationId" to id, "outcome" to outcome, "category" to category,
                "elapsedMillis" to started.elapsedNow().inWholeMilliseconds.toString(),
            ))
        }
    }
}

internal expect fun defaultFixtureBaseUrl(): String
