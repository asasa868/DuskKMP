/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 为桌面与网页宿主显式登记渠道集合及惰性单例。
 */
package io.github.asasa868.dusk.recipes.di

import io.github.asasa868.dusk.core.di.BindingKey
import io.github.asasa868.dusk.core.di.DuskDI

object HostAnalytics {
    const val scope = "recipes.analytics"
    private val sinks = BindingKey<Set<AnalyticsSink>>("sinks", scope)
    val registry = BindingKey<AnalyticsRegistry>("registry", scope)

    fun install(container: DuskDI, channels: Set<AnalyticsSink>) {
        container.put(sinks, channels.toSet())
        container.lazyPut(registry) { AnalyticsRegistry(container.find(sinks)) }
    }
}
