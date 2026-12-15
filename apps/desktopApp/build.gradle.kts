import java.io.Serializable
import java.security.MessageDigest
import org.gradle.jvm.application.tasks.CreateStartScripts

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    application
}

tasks.withType<Sync>().configureEach {
    duplicatesStrategy = DuplicatesStrategy.FAIL
}

// 桥接制品与实现制品可能使用相同的归档文件名。
// 保留两份制品，并让分发目录与生成的启动脚本使用一致名称。
class NameDesktopJars : Action<FileCopyDetails>, Serializable {
    override fun execute(details: FileCopyDetails) {
        if (details.name.endsWith(".jar")) {
            val hash = MessageDigest.getInstance("SHA-256").digest(details.file.readBytes())
                .take(8).joinToString("") { "%02x".format(it) }
            details.name = details.name.removeSuffix(".jar") + "-$hash.jar"
        }
    }
}

val desktopRuntimeDirectory = layout.buildDirectory.dir("desktop-runtime")
val prepareDesktopRuntime by tasks.registering(Sync::class) {
    from(tasks.named("jar"))
    from(configurations.runtimeClasspath)
    into(desktopRuntimeDirectory)
    eachFile(NameDesktopJars())
}

tasks.named<CreateStartScripts>("startScripts") {
    dependsOn(prepareDesktopRuntime)
    classpath = files(desktopRuntimeDirectory.map { it.asFileTree })
    doLast {
        // 窗口命令行有长度上限；分发目录已包含全部且唯一命名的运行库。
        windowsScript.writeText(windowsScript.readText().replace(Regex("(?m)^set CLASSPATH=.*$"), "set CLASSPATH=%APP_HOME%/lib/*"))
    }
}

distributions.named("main") {
    contents.eachFile(NameDesktopJars())
}

kotlin.sourceSets.getByName("main").kotlin.srcDir(rootProject.file("samples/benchmark/src/shared/kotlin"))

dependencies {
    implementation(project(":dusk-storage"))
    testImplementation(kotlin("test"))
    implementation(project(":composeApp"))
    implementation(compose.desktop.currentOs)
}

application {
    mainClass = "io.github.asasa868.dusk.samples.desktop.MainKt"
}
