plugins { id("dusk.library") }

kotlin {
    sourceSets {
        getByName("androidMain").dependencies { api(libs.androidx.activity) }
        commonMain.dependencies { api(libs.kotlinx.coroutines.core) }
    }
}

val versionSource = layout.buildDirectory.dir("generated/duskVersion")
val generateDuskVersion by tasks.registering {
    val release = project.version.toString()
    inputs.property("release", release)
    outputs.dir(versionSource)
    doLast {
        versionSource.get().file("DuskVersion.kt").asFile.writeText("""
            package io.github.asasa868.dusk.core.util

            /** 读取当前构建的发布版本。 */
            public object DuskVersion {
                /** 返回与发布坐标一致的版本号。 */
                public fun current(): String = "$release"
            }
        """.trimIndent())
    }
}
kotlin.sourceSets.commonMain { kotlin.srcDir(generateDuskVersion) }
