package io.github.asasa868.dusk.state.retry

import kotlinx.coroutines.*
import kotlin.random.Random

/** 尝试次数包含首发，等待时间含抖动且受最大值限制。 */
public class BackoffPolicy(
    private val maxAttempts: Int = 3, private val initialDelayMillis: Long = 250,
    private val maxDelayMillis: Long = 10_000, private val multiplier: Double = 2.0,
    private val jitter: Double = 0.0, private val random: () -> Double = { Random.nextDouble() },
    private val shouldRetry: (Throwable) -> Boolean = { true },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    init {
        require(maxAttempts > 0 && initialDelayMillis >= 0 && maxDelayMillis >= initialDelayMillis)
        require(multiplier.isFinite() && multiplier >= 1 && jitter in 0.0..1.0)
    }

    /** 从第一次开始传入序号，取消及不可重试错误直接透传。 */
    public suspend fun <T> execute(block: suspend (Int) -> T): T {
        var interval = initialDelayMillis.toDouble()
        var attempt = 1
        while (true) {
            currentCoroutineContext().ensureActive()
            try { return block(attempt) } catch (error: Exception) {
                if (error is CancellationException || attempt >= maxAttempts || !shouldRetry(error)) throw error
                val factor = 1 + jitter * (2 * random().coerceIn(0.0, 1.0) - 1)
                sleep((interval * factor).toLong().coerceIn(0, maxDelayMillis))
                interval = (interval * multiplier).coerceAtMost(maxDelayMillis.toDouble())
                attempt++
            }
        }
    }
}
