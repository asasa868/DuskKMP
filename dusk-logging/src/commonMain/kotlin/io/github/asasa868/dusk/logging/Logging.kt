package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskEnvironment
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.DuskResource
import io.github.asasa868.dusk.core.DuskService
import io.github.asasa868.dusk.core.DuskDiagnostic
import io.github.asasa868.dusk.core.DuskLifecycleException
import io.github.asasa868.dusk.core.DuskPhase
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ResourceOwnership
import io.github.asasa868.dusk.core.ServiceKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration
import kotlin.time.Instant

/** 从低到高的输出级别；是否输出还受组件总开关控制。 */
public enum class LogLevel { DEBUG, INFO, WARN, ERROR }

/** 已脱敏的事件；时间戳取墙钟，运行耗时取可注入的单调时间源。 */
public data class LogEvent(
    public val timestamp: Instant,
    public val uptime: Duration,
    public val level: LogLevel,
    public val tag: String,
    public val message: String,
    public val fields: Map<String, String>,
)

/** 输出端只接收已脱敏事件；并发调用时输出端需保证自身线程安全。 */
public interface LogSink : DuskResource {
    /** 同步交付一次事件；失败向调用方传播，不能伪装成输出成功。 */
    public fun emit(event: LogEvent)
}

/** 标准输出端，不访问磁盘、不注册系统钩子，可作为纯公共代码的默认端。 */
public class ConsoleLogSink : LogSink {
    override fun emit(event: LogEvent) { println(formatEvent(event)) }
    override suspend fun close() {}
}

internal expect fun platformConsoleLogSink(): LogSink

/**
 * 默认关闭的日志配置；自定义输出端默认借用。
 * 任意无标识的秘密无法自动识别，已知秘密应加入敏感值集合，业务仍不得主动记录正文和凭据。
 */
public data class LoggingConfiguration(
    public val enabled: Boolean = false,
    public val minimumLevel: LogLevel = LogLevel.INFO,
    public val sink: LogSink? = null,
    public val sinkOwnership: ResourceOwnership = ResourceOwnership.BORROWED,
    public val sensitiveKeys: Set<String> = emptySet(),
    public val sensitiveValues: Set<String> = emptySet(),
    public val trustedDiagnostics: Boolean = false,
)

/** 可选日志组件；引用标记或读取键不会创建输出端、访问目录或产生日志。 */
public object Logging : DuskPlugin<LoggingConfiguration, DuskLogger> {
    override val key: ServiceKey<DuskLogger> = ServiceKey("logging")

    override fun freeze(configuration: LoggingConfiguration): LoggingConfiguration = configuration.copy(
        sensitiveKeys = configuration.sensitiveKeys.toSet(),
        sensitiveValues = configuration.sensitiveValues.toSet(),
    )

    override fun validate(configuration: LoggingConfiguration) {
        require(configuration.sensitiveValues.none { it.isEmpty() }) { "敏感值不能是空字符串" }
        require(configuration.sensitiveKeys.none { it.isBlank() }) { "敏感字段名不能为空白" }
    }

    override suspend fun create(context: DuskContext, configuration: LoggingConfiguration): ResourceBinding<DuskLogger> =
        ResourceBinding(DuskLogger(context.environment, configuration))
}

private data class LogLease(val closed: Boolean = false, val calls: Int = 0)

/** 独立日志实例；所有输出端都在脱敏之后调用，关闭等待在途交付完成。 */
public class DuskLogger internal constructor(
    private val environment: DuskEnvironment,
    private val configuration: LoggingConfiguration,
) : DuskService() {
    private val sink = configuration.sink ?: platformConsoleLogSink()
    private val ownsSink = configuration.sink == null || configuration.sinkOwnership == ResourceOwnership.OWNED
    private val start = environment.timeSource.markNow()
    private val redactor = LogRedactor(configuration.sensitiveKeys, configuration.sensitiveValues)
    private val lease = MutableStateFlow(LogLease())
    private val closeGate = Mutex()
    private val closeResult = CompletableDeferred<Throwable?>()

    /** 记录事件；关闭后拒绝调用，级别与总开关过滤发生在构造事件和调用输出端之前。 */
    public fun log(level: LogLevel, tag: String, message: String, fields: Map<String, String> = emptyMap()) {
        ensureServiceActive()
        while (true) {
            val before = lease.value
            if (before.closed) throw DuskLifecycleException(DuskPhase.CLOSED)
            if (lease.compareAndSet(before, before.copy(calls = before.calls + 1))) break
        }
        try {
            if (!configuration.enabled || level < configuration.minimumLevel) return
            sink.emit(LogEvent(
                environment.clock.now(), start.elapsedNow(), level, redactor.text(tag), redactor.text(message),
                fields.entries.associate { (key, value) ->
                    redactor.text(key) to if (redactor.sensitive(key)) REDACTED else redactor.text(value)
                },
            ))
        } finally {
            lease.update { it.copy(calls = it.calls - 1) }
        }
    }

    /** 复用已有级别、脱敏和所有权约定。 */
    public fun write(level: LogLevel, tag: String, text: String) { log(level, tag, text) }

    /** 记录普通诊断事件；关联编号等非敏感结构化字段由调用方传入。 */
    public fun info(tag: String, message: String, fields: Map<String, String> = emptyMap()): Unit =
        log(LogLevel.INFO, tag, message, fields)

    /** 默认仅记录白名单；受信任模式须显式打开，附加信息仍统一脱敏后交付输出端。 */
    public fun diagnostic(event: DuskDiagnostic, failure: Throwable? = null, details: Map<String, String> = emptyMap()) {
        val fields = linkedMapOf("category" to event.category, "code" to event.code, "phase" to event.phase.name)
        event.correlationId?.let { fields["correlationId"] = it }
        if (configuration.trustedDiagnostics) {
            fields.putAll(details)
            failure?.let { fields["failure"] = it.stackTraceToString() }
        }
        log(LogLevel.INFO, "dusk.diagnostic", "诊断事件", fields)
    }

    /** 标记关闭并等待在途事件；仅在拥有输出端时关闭输出端，并缓存关闭结果。 */
    override suspend fun close() {
        withContext(NonCancellable) {
            val leader = closeGate.withLock {
                if (lease.value.closed) false else {
                    lease.update { it.copy(closed = true) }
                    true
                }
            }
            if (leader) {
                var failure: Throwable? = null
                try {
                    withTimeout(environment.closeTimeoutMillis) {
                        lease.first { it.calls == 0 }
                        if (ownsSink) sink.close()
                    }
                } catch (error: Throwable) { failure = error }
                finally { closeResult.complete(failure) }
            }
            closeResult.await()?.let { throw it }
        }
    }
}

internal const val REDACTED = "[已脱敏]"

internal class LogRedactor(keys: Set<String>, values: Set<String>) {
    private val keys = (keys + setOf("authorization", "cookie", "password", "token", "secret", "apikey"))
        .map { normalize(it) }
    private val values = values.sortedByDescending { it.length }
    private val header = Regex("\\b(authorization|set-cookie|cookie)[\\\"']?\\s*[:=]\\s*[^\\r\\n]*", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val credential = Regex("\\b(password|access[_-]?token|refresh[_-]?token|token|secret|api[_-]?key)[\\\"']?\\s*[:=]\\s*(\\\"[^\\\"]*\\\"|'[^']*'|[^,;\\s}&]+)", RegexOption.IGNORE_CASE)
    private val bearer = Regex("\\bBearer\\s+[A-Za-z0-9._~+/=-]+", RegexOption.IGNORE_CASE)

    fun sensitive(key: String): Boolean = keys.any { normalize(key).contains(it) }

    fun text(input: String): String {
        var text = input
        for (value in values) text = text.replace(value, REDACTED)
        text = header.replace(text) { it.groupValues[1] + "=" + REDACTED }
        text = credential.replace(text) { it.groupValues[1] + "=" + REDACTED }
        text = Regex("\\?[^\\s\\\"<>]*").replace(text, "?" + REDACTED)
        return bearer.replace(text, "Bearer " + REDACTED)
    }

    private fun normalize(value: String): String = value.lowercase().filter { it.isLetterOrDigit() }
}

internal fun formatEvent(event: LogEvent): String =
    event.timestamp.toString() + " " + event.level.name + " [" + event.tag.replace('\n', ' ').replace('\r', ' ') + "] " +
        event.message.replace('\n', ' ').replace('\r', ' ') + " " + event.fields.toString() + " +" + event.uptime
