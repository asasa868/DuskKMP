package io.github.asasa868.dusk.samples.android

import android.util.Xml
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.runner.Description
import org.junit.runner.Result
import org.junit.runner.notification.RunListener

/** 将运行器的真实结果写成标准测试报告，供指定设备的 adb 执行路径取回。 */
class XmlEvidenceListener : RunListener() {
    private val executed = mutableListOf<Description>()
    override fun testFinished(description: Description) { executed += description }
    override fun testRunFinished(result: Result) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = File(instrumentation.targetContext.filesDir,
            InstrumentationRegistry.getArguments().getString("checkpointRun") ?: "q010-android").apply { mkdirs() }
        File(directory, "instrumentation-results.xml").outputStream().use { stream ->
            val xml = Xml.newSerializer()
            xml.setOutput(stream, "UTF-8")
            xml.startDocument("UTF-8", true)
            xml.startTag(null, "testsuite")
            xml.attribute(null, "name", "AndroidJourneyTest")
            xml.attribute(null, "tests", result.runCount.toString())
            xml.attribute(null, "failures", result.failureCount.toString())
            xml.attribute(null, "errors", "0")
            xml.attribute(null, "skipped", result.ignoreCount.toString())
            xml.attribute(null, "time", (result.runTime / 1000.0).toString())
            for (description in executed) {
                xml.startTag(null, "testcase")
                xml.attribute(null, "classname", description.className ?: "unknown")
                xml.attribute(null, "name", description.methodName ?: description.displayName)
                for (failure in result.failures.filter { it.description == description }) {
                    xml.startTag(null, "failure")
                    xml.attribute(null, "message", failure.message ?: "测试失败")
                    xml.text(failure.trace)
                    xml.endTag(null, "failure")
                }
                xml.endTag(null, "testcase")
            }
            xml.endTag(null, "testsuite")
            xml.endDocument()
        }
    }
}
