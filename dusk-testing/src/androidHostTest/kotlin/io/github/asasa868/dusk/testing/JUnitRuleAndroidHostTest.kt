/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:12"
 * @version 0.1.0-alpha01
 * @description 安卓主机验证 JUnit 规则与公共替身断言。
 */
package io.github.asasa868.dusk.testing

import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.testing.harness.DuskJUnitRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.runner.Description
import org.junit.runners.model.Statement
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.JUnitCore

class AndroidHostRuleSample {
    @get:Rule val rule = DuskJUnitRule({ PluginPlan().apply { install(CounterPlugin, "android-host") } }, 5_000)
    @Test fun usesHarness() = runBlocking {
        assertEquals("android-host", rule.harness.runtime.service(CounterPlugin.key).id)
        rule.harness.clock.advanceBy(10)
        assertEquals(10L, rule.harness.clock.millis.value)
    }
}

class JUnitRuleAndroidHostTest {
    @Test fun ruleCreatesAndClosesHarnessPerTest() {
        val result = JUnitCore.runClasses(AndroidHostRuleSample::class.java)
        assertEquals(1, result.runCount)
        assertEquals(0, result.failureCount)
    }

    @Test fun ruleCleansUpOnFailure() {
        val rule = DuskJUnitRule({ PluginPlan() })
        val failure = AssertionError("用例失败")
        val statement = object : Statement() {
            override fun evaluate() { throw failure }
        }
        val result = runCatching { rule.apply(statement, Description.EMPTY).evaluate() }
        assertSame(failure, result.exceptionOrNull())
        assertTrue(rule.harness.scope.coroutineContext[Job]!!.isCompleted)
        assertTrue(runCatching { rule.harness.runtime }.isFailure)
    }
}
