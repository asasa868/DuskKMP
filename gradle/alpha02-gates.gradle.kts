import org.gradle.api.artifacts.ProjectDependency
import groovy.json.JsonOutput

tasks.register("checkAlpha02Dependencies") {
    group = "verification"
    description = "校验聚合导出、核心依赖边界与模块无环，并验证拒绝反例。"
    // 配置期提取不可序列化的项目模型，执行期只保留稳定值。
    val report = run {
        val expected = setOf("dusk-core", "dusk-state", "dusk-logging", "dusk-network")
        fun validateStarter(modules: Collection<String>) {
            check(modules.size == expected.size && modules.toSet() == expected) { "聚合导出必须精确等于四个基础模块" }
        }
        val starter = project(":dusk-starter").configurations.getByName("commonMainApi").dependencies
            .filterIsInstance<ProjectDependency>().map { it.name }
        validateStarter(starter)
        check(project(":dusk-starter").fileTree("src/commonMain").matching { include("**/*.kt") }.isEmpty) { "聚合模块不能包含运行时实现" }
        check(runCatching { validateStarter(starter + "dusk-compose") }.isFailure) { "门禁未拒绝额外可选模块" }
        check(runCatching { validateStarter(starter - "dusk-network") }.isFailure) { "门禁未拒绝缺失模块" }
        val libraries = subprojects.filter { it.name.startsWith("dusk-") }
        val full = project(":dusk-starter-full")
        val exports = full.configurations.getByName("commonMainApi").dependencies.map { it.name }
        val production = libraries.map { it.name }.toSet() - expected - setOf("dusk-starter-full", "dusk-debug", "dusk-testing")
        fun validateFull(names: List<String>) {
            check(names.size == production.size && names.toSet() == production) { "完整聚合必须精确导出生产模块" }
        }
        validateFull(exports)
        check(full.fileTree("src").files.isEmpty()) { "完整聚合必须零源码" }
        check(runCatching { validateFull(exports + "dusk-debug") }.isFailure)
        check(runCatching { validateFull(exports - "dusk-preset") }.isFailure)
        for (target in listOf("android", "jvm", "wasmJs")) {
            val components = full.configurations.getByName(target + "RuntimeClasspath").incoming.resolutionResult.allComponents
            val names = components.mapNotNull { it.moduleVersion?.name }.toSet()
            check(names.none { it.startsWith("dusk-debug") || it.startsWith("dusk-testing") || it.startsWith("hilt-") || it.startsWith("benchmark-") })
            check(names.containsAll(production + expected)) { "完整聚合目标依赖缺失：" + (production + expected - names) }
        }
        val desktopModules = libraries.filter { it.file("src/desktopMain/kotlin").isDirectory }
        desktopModules.forEach { module ->
            val sources = module.extensions.extraProperties["duskDesktopSource"] as Set<*>
            check(module.file("src/desktopMain/kotlin") in sources) { "桌面源码未纳入虚拟机目标" }
        }
        val productionConfigurations = setOf("commonMainApi", "commonMainImplementation", "androidMainApi", "androidMainImplementation",
            "jvmMainApi", "jvmMainImplementation", "wasmJsMainApi", "wasmJsMainImplementation")
        val graph = libraries.associate { module -> module.name to module.configurations.filter { it.name in productionConfigurations }.flatMap { configuration ->
            configuration.dependencies.filterIsInstance<ProjectDependency>().map { it.name }
        }.distinct() }
        fun validateAcyclic(edges: Map<String, List<String>>) {
            val visiting = mutableSetOf<String>()
            val visited = mutableSetOf<String>()
            fun visit(node: String) {
                if (node in visited) return
                check(visiting.add(node)) { "模块依赖存在环" }
                edges[node].orEmpty().forEach { visit(it) }
                visiting.remove(node)
                visited += node
            }
            edges.keys.forEach { visit(it) }
        }
        validateAcyclic(graph)
        check(runCatching { validateAcyclic(graph + ("dusk-core" to listOf("dusk-starter"))) }.isFailure) { "门禁未拒绝依赖环" }
        val dependencyRows = mutableMapOf<String, List<String>>()
        for (moduleName in listOf("dusk-core", "dusk-state", "dusk-starter")) {
            val module = project(":" + moduleName)
            for (configurationName in listOf("jvmRuntimeClasspath", "androidRuntimeClasspath", "wasmJsRuntimeClasspath")) {
                val configuration = module.configurations.findByName(configurationName) ?: error("缺少目标配置：" + configurationName)
                val components = configuration.incoming.resolutionResult.allComponents.mapNotNull { it.moduleVersion }
                val coordinates = components.map { it.toString() }.sorted()
                dependencyRows[moduleName + ":" + configurationName] = coordinates
                check(components.none { it.group.contains("compose") || it.group.contains("room") || it.group.contains("sqldelight") }) { "纯基础依赖引入界面或数据库" }
                check(components.none { it.name.contains("fixture") || it.name.startsWith("ktor-client-mock") || it.name.startsWith("kotlinx-coroutines-test") }) { "运行时依赖引入测试夹具" }
                if (moduleName != "dusk-starter") check(components.none { it.group == "io.ktor" }) { "未选择网络却解析网络依赖" }
            }
        }
        JsonOutput.prettyPrint(JsonOutput.toJson(mapOf(
            "result" to "通过", "fullExports" to exports.sorted(), "starterExports" to starter.sorted(), "graph" to graph, "desktopSources" to desktopModules.map { it.name },
            "resolvedDependencies" to dependencyRows, "negativeOptionalModule" to "已拒绝", "negativeCycle" to "已拒绝",
        )))
    }
    val output = layout.buildDirectory.file("reports/alpha02/dependency-gates.json").get().asFile
    inputs.property("dependencyReport", report)
    outputs.file(output)
    doLast {
        output.parentFile.mkdirs()
        output.writeText(report)
        println("ALPHA02_DEPENDENCY_GATES_OK " + output.absolutePath)
    }
}
