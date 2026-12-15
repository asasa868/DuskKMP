package io.github.asasa868.dusk.core

import io.github.asasa868.dusk.core.plugin.InitStage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.time.Clock
import kotlin.time.TimeSource

/** 统一可挂起的资源释放契约；实现须明确重复关闭的行为。 */
public interface DuskResource {
    /** 释放本对象拥有的资源；借用资源不得被连带关闭。 */
    public suspend fun close()
}

/** 稳定的生命周期错误，不携带资源或配置内容。 */
public class DuskLifecycleException(public val phase: DuskPhase) : IllegalStateException(
    "框架服务不可用：" + phase.name,
)

/** 服务共同的失效边界；组件的公开操作必须先检查此边界。 */
public class DuskLifecycle internal constructor() {
    private val state = MutableStateFlow(DuskPhase.NEW)
    public val phase: DuskPhase get() = state.value
    internal fun transition(phase: DuskPhase) { state.value = phase }
    /** 创建阶段允许组件调用依赖，关闭开始后立即拒绝缓存引用的操作。 */
    public fun ensureActive() {
        if (phase != DuskPhase.CREATING && phase != DuskPhase.READY) throw DuskLifecycleException(phase)
    }
}

/** 插件服务基类；缓存引用与框架共享失效边界，公开操作通过检查边界保护。 */
public abstract class DuskService : DuskResource {
    private var lifecycle: DuskLifecycle? = null
    internal fun bind(lifecycle: DuskLifecycle) {
        check(this.lifecycle == null) { "服务不能重复绑定框架实例" }
        this.lifecycle = lifecycle
    }
    /** 子类在每个公开服务操作前调用，关闭期间也必须拒绝新操作。 */
    protected fun ensureServiceActive() { lifecycle?.ensureActive() }
}

/** 区分由框架释放的资源与由宿主负责的借用资源。 */
public enum class ResourceOwnership { OWNED, BORROWED }

/** 组件创建结果；资源转交框架后，框架按所有权逆序关闭。 */
public data class ResourceBinding<Service : DuskResource>(
    public val service: Service,
    public val ownership: ResourceOwnership = ResourceOwnership.OWNED,
)

/** 类型化服务键；身份由键对象决定，同名不同键不能混装。 */
public class ServiceKey<Service : DuskResource>(public val name: String) {
    init {
        require(name.matches(Regex("[a-z][a-z0-9.-]{0,63}"))) { "服务键必须为有限长度的标识符" }
    }

    override fun toString(): String = "ServiceKey(" + name + ")"
}

/** 可注入的工作调度器；不假定所有平台都有独立的磁盘线程池。 */
public data class DuskDispatchers(public val worker: CoroutineDispatcher = Dispatchers.Default)

/** 宿主依赖；时间与调度可替换，每项资源的关闭都有有限等待预算。 */
public data class DuskEnvironment(
    public val clock: Clock = Clock.System,
    public val timeSource: TimeSource = TimeSource.Monotonic,
    public val dispatchers: DuskDispatchers = DuskDispatchers(),
    public val closeTimeoutMillis: Long = 5_000,
)

/** 实例的可观察生命周期；关闭完成不代表所有外部借用资源也已关闭。 */
public enum class DuskPhase { NEW, CONFIGURING, CREATING, READY, CLOSING, CLOSED, FAILED }

/** 可展示的失败类别；取消保持协程异常语义，不是普通失败类别。 */
public enum class FailureCategory { TRANSPORT, TIMEOUT, HTTP, DECODING, BUSINESS, PLATFORM_UNSUPPORTED, UNKNOWN }

/** 跨模块唯一的安全错误模型；不保留原始异常与调用栈。 */
public data class DuskFailure(
    public val message: String,
    public val code: String = "task_failed",
    public val category: FailureCategory = FailureCategory.UNKNOWN,
    public val correlationId: String? = null,
)

/** 默认诊断协议只接受白名单字段；异常链与配置快照没有输出入口。 */
public data class DuskDiagnostic(
    public val category: String,
    public val code: String,
    public val phase: DuskPhase,
    public val correlationId: String? = null,
)

/** 只包含组件标识和释放结果的快照，不携带配置、平台句柄或原始异常。 */
public data class DuskSnapshot(
    public val phase: DuskPhase,
    public val installedPlugins: List<String>,
    public val failedClosures: List<String>,
)

/** 创建阶段，用于区分配置拒绝与安装后的资源回滚。 */
public enum class InitializationStage { CONFIGURATION, INSTALLATION }

/** 稳定的创建失败信息；原始原因仅保留在异常链，不能作为界面文案。 */
public class DuskInitializationException internal constructor(
    public val stage: InitializationStage,
    public val pluginName: String?,
    public val rollbackFailedKeys: List<String>,
    cause: Throwable,
) : IllegalStateException("框架创建失败：" + stage.name, cause)

/** 关闭失败仍继续释放其余资源，失败项通过标识列表与附加异常保留。 */
public class DuskCloseException internal constructor(
    public val failedKeys: List<String>,
) : IllegalStateException("框架资源关闭失败")

/**
 * 最小类型化组件协议；本预发布阶段仅承诺内置组件的兼容性。
 * 配置冻结与校验必须没有运行时副作用；创建中未交付的资源由组件自行补偿。
 */
public interface DuskPlugin<Configuration : Any, Service : DuskService> {
    /** 本组件持有的稳定类型化键。 */
    public val key: ServiceKey<Service>

    /** 声明创建时可访问的依赖；不得通过未声明的服务获取隐式依赖。 */
    public val dependencies: Set<ServiceKey<*>> get() = emptySet()

    /** 宿主未显式指定阶段时采用的默认阶段；延迟插件须覆盖为 DEFERRED。 */
    public val defaultStage: InitStage get() = InitStage.STARTUP

    /** 复制可变配置，产出不会再随宿主修改而变化的安装快照。 */
    public fun freeze(configuration: Configuration): Configuration

    /** 校验冻结配置；抛出异常将使整个创建过程在副作用前终止。 */
    public fun validate(configuration: Configuration) {}

    /** 创建服务并交付所有权；此时声明的依赖已准备完成。 */
    public suspend fun create(context: DuskContext, configuration: Configuration): ResourceBinding<Service>
}

/** 单次组件创建上下文，只能访问本组件显式声明且已经就绪的依赖。 */
public class DuskContext internal constructor(
    public val environment: DuskEnvironment,
    public val scope: CoroutineScope,
    public val lifecycle: DuskLifecycle,
    private val services: Map<ServiceKey<*>, DuskResource>,
    private val allowedKeys: Set<ServiceKey<*>>,
) {
    /** 获取依赖服务；未声明或未安装时明确拒绝，不按字符串进行类型转换。 */
    public fun <Service : DuskResource> service(key: ServiceKey<Service>): Service {
        lifecycle.ensureActive()
        check(key in allowedKeys) { "组件未声明此依赖：" + key.name }
        @Suppress("UNCHECKED_CAST")
        return (services[key] ?: error("依赖尚未就绪：" + key.name)) as Service
    }
}
