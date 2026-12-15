package io.github.asasa868.dusk.logging.crash

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.logging.*

/** 日志实例由调用方拥有，回调只接收脱敏文本。 */
public class CrashOptions(
    public val logger: DuskLogger, public val sensitiveValues: Set<String> = emptySet(),
    public val onCrash: (String) -> Unit = {},
)
/** 注册进程异常处理器或网页错误事件，关闭恢复前任。 */
public object CrashPlugin : DuskPlugin<CrashOptions, CrashService> {
    override val key: ServiceKey<CrashService> = ServiceKey("logging.crash")
    override fun freeze(configuration: CrashOptions): CrashOptions = CrashOptions(
        configuration.logger, configuration.sensitiveValues.toSet(), configuration.onCrash,
    )
    override suspend fun create(context: DuskContext, configuration: CrashOptions): ResourceBinding<CrashService> =
        ResourceBinding(install(configuration))
    /** 显式安装并返回可关闭的句柄。 */
    public fun install(options: CrashOptions): CrashService {
        require(options.sensitiveValues.none { it.isEmpty() })
        val redactor = LogRedactor(emptySet(), options.sensitiveValues)
        return CrashService(installHook { raw ->
            val safe = redactor.text(raw)
            runCatching { options.logger.log(LogLevel.ERROR, "dusk.crash", safe) }
            runCatching { options.onCrash(safe) }
        })
    }
}
/** 只释放本次注册的异常钩子。 */
public class CrashService internal constructor(private val hook: DuskResource) : DuskService() {
    override suspend fun close() { hook.close() }
}
internal expect fun installHook(report: (String) -> Unit): DuskResource
