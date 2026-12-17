/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 独立 JVM 和浏览器消费者执行同一组入口。
 */
plugins {
    kotlin("multiplatform")
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.compose.compiler) apply false
}
val profile = extra["profile"] as String
if (profile in setOf("full", "debug", "testing")) {
    // 只有带界面模块的组合才需要 Compose 插件提供的 Skiko 浏览器测试运行时。
    apply(plugin = libs.plugins.compose.multiplatform.get().pluginId)
    apply(plugin = libs.plugins.compose.compiler.get().pluginId)
}
val candidate = providers.gradleProperty("duskCandidateVersion").get()
kotlin {
    jvm()
    wasmJs {
        browser { testTask { useKarma { useChromeHeadless() } } }
        binaries.executable()
    }
    sourceSets {
        commonMain {
            kotlin.srcDir("../entries/$profile")
            dependencies {
                (project.extra["coordinates"] as List<*>).forEach { implementation(it.toString()) }
                if (profile == "debug") implementation("io.github.asasa868:dusk-debug:$candidate")
                // 测试工具组合的界面依赖只在测试源集，主源集仍需满足编译器运行时检查。
                if (profile == "testing") compileOnly(libs.compose.runtime)
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            if (profile == "testing") implementation("io.github.asasa868:dusk-testing:$candidate")
        }
        if (profile == "testing") commonTest { kotlin.srcDir("../test-entries") }
    }
}
