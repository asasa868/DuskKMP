/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 冻结渠道集合并将事件逐一交给渠道。
 */
package io.github.asasa868.dusk.recipes.di

interface AnalyticsSink {
    val name: String
    fun track(event: String)
}

/** 各端使用相同的分发规则，拒绝空集合与重名渠道。 */
class AnalyticsRegistry(sinks: Set<AnalyticsSink>) {
    private val channels = sinks.sortedBy { it.name }
    val sinkNames: List<String> get() = channels.map { it.name }

    init {
        require(channels.isNotEmpty() && channels.none { it.name.isBlank() })
        require(sinkNames.distinct().size == channels.size) { "渠道名称重复" }
    }

    fun track(event: String) {
        require(event.isNotBlank())
        channels.forEach { it.track(event) }
    }
}
