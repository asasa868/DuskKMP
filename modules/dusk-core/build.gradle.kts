plugins { id("dusk.library") }

kotlin {
    sourceSets {
        getByName("androidMain").dependencies { api(libs.androidx.activity) }
        commonMain.dependencies { api(libs.kotlinx.coroutines.core) }
    }
}

abstract class GenerateDuskVersion : DefaultTask() {
    @get:Input
    abstract val release: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        outputDirectory.file("DuskVersion.kt").get().asFile.writeText("""
            package io.github.asasa868.dusk.core.util

            /** 读取当前构建的发布版本。 */
            public object DuskVersion {
                /** 返回与发布坐标一致的版本号。 */
                public fun current(): String = "${release.get()}"
            }
        """.trimIndent())
    }
}

val generateDuskVersion = tasks.register<GenerateDuskVersion>("generateDuskVersion") {
    release.set(project.version.toString())
    outputDirectory.set(layout.buildDirectory.dir("generated/duskVersion"))
}
kotlin.sourceSets.commonMain { kotlin.srcDir(generateDuskVersion) }
