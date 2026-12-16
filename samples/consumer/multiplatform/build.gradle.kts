/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 独立 JVM 和浏览器消费者执行同一组入口。
 */
plugins { kotlin("multiplatform") }
val profile = extra["profile"] as String
val candidate = providers.gradleProperty("duskCandidateVersion").get()
kotlin {
    jvm()
    wasmJs { browser { testTask { useKarma { useChromeHeadless() } } } }
    sourceSets {
        commonMain {
            kotlin.srcDir("../entries/$profile")
            dependencies {
                (project.extra["coordinates"] as List<*>).forEach { implementation(it.toString()) }
                if (profile == "debug") implementation("io.github.asasa868:dusk-debug:$candidate")
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            if (profile == "testing") implementation("io.github.asasa868:dusk-testing:$candidate")
        }
        if (profile == "testing") commonTest { kotlin.srcDir("../test-entries") }
    }
}
