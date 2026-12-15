/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 网页运行时登记策略与真实内核计数，安装阶段绝不初始化内核。
 */
package io.github.asasa868.dusk.webview.core

import io.github.asasa868.dusk.core.DuskService
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** 测试宿主按协程隔离装配，避免覆盖进程默认网页策略。 */
public class IsolatedWebPolicy : AbstractCoroutineContextElement(Key) {
    public companion object Key : CoroutineContext.Key<IsolatedWebPolicy>
}

/** 网页运行时服务，同时以伴随对象暴露策略与内核计数。 */
public class DuskWebViewRuntime internal constructor(
    public val hostPolicy: DuskWebViewPolicy,
) : DuskService() {
    override suspend fun close() {}

    public companion object {
        private var installedPolicy: DuskWebViewPolicy? = null
        private var kernelCreations: Int = 0
        private var suffixAttempted: Boolean = false
        private var suffixApplied: Boolean = false
        private val DEFAULT_POLICY: DuskWebViewPolicy = DuskWebViewPolicy()

        /** 是否已由插件冻结策略。 */
        public fun isInstalled(): Boolean = installedPolicy != null

        /** 当前生效策略，未安装时返回安全默认策略。 */
        public fun policy(): DuskWebViewPolicy = installedPolicy ?: DEFAULT_POLICY

        /** 冻结插件策略，不触碰内核。 */
        public fun install(policy: DuskWebViewPolicy) { installedPolicy = policy }

        /** 已创建的真实内核数量，冷启动必须为零。 */
        public val kernelInitializations: Int get() = kernelCreations

        /** 记录一次真实内核创建。 */
        public fun recordKernelInitialization() { kernelCreations++ }

        /** 首次创建内核前设置多进程数据目录，同一进程只尝试一次。 */
        public fun ensureDataDirectorySuffix(): Boolean {
            val suffix = policy().dataDirectorySuffix ?: return false
            if (suffixAttempted) return suffixApplied
            suffixAttempted = true
            suffixApplied = platformApplyDataDirectorySuffix(suffix)
            return suffixApplied
        }

        /** 最近一次数据目录后缀是否实际生效。 */
        public fun dataDirectorySuffixApplied(): Boolean = suffixApplied

        /** 清空登记状态与计数，供插件回滚与测试隔离使用。 */
        public fun reset() {
            installedPolicy = null
            kernelCreations = 0
            suffixAttempted = false
            suffixApplied = false
        }
    }
}
