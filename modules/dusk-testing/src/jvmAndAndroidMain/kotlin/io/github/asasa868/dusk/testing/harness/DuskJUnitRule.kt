/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:05"
 * @version 0.1.0-alpha01
 * @description JUnit4 测试规则，为每个测试方法创建并关闭独立测试基座。
 */
package io.github.asasa868.dusk.testing.harness

import io.github.asasa868.dusk.core.plugin.PluginPlan
import kotlinx.coroutines.runBlocking
import org.junit.rules.TestRule
import org.junit.rules.Timeout
import org.junit.runner.Description
import org.junit.runners.model.Statement

/** 每个 JUnit 用例获得新运行时、独立替身与超时保护。 */
public class DuskJUnitRule(
    private val plan: () -> PluginPlan,
    private val timeoutMillis: Long = 10_000L,
) : TestRule {
    /** 当前用例的测试基座，规则执行开始后可用。 */
    public lateinit var harness: DuskTestHarness
        private set

    override fun apply(base: Statement, description: Description): Statement {
        val timed = Timeout.millis(timeoutMillis).apply(base, description)
        return object : Statement() {
            override fun evaluate() {
                val created = runBlocking { DuskTestHarness.create(plan()) }
                harness = created
                val test = runCatching { timed.evaluate() }
                val cleanup = runCatching { runBlocking { created.close() } }
                test.exceptionOrNull()?.let { failure ->
                    cleanup.exceptionOrNull()?.let { failure.addSuppressed(it) }
                    throw failure
                }
                cleanup.getOrThrow()
            }
        }
    }
}
