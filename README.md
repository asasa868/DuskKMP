# DuskKMP

DuskKMP 是面向 Kotlin Multiplatform 的模块化核心、状态、日志与 HTTP 库。当前 alpha02 实现和受测目标为 Android host、Desktop JVM 与 WasmGC 浏览器；iOS 仍暂停验收。项目版本保持 0.1.0-alpha01；alpha02 与 0.1.0 试用候选是内部工作包阶段，尚未公开发布。

## 使用库

从空 KMP 工程开始接入的完整步骤见 [接入指南](docs/接入指南.zh-CN.md)：先获取同一修订的源码资料快照（或含该修订的仓库）与完整隔离候选 Maven 仓库，再创建自带 Desktop、Android 宿主和 Wasm 浏览器入口的空模板。当前真实候选坐标为 io.github.asasa868:dusk-starter:0.1.0-alpha01，仅在隔离候选仓库中可解析；没有公共发布或公共模板下载声明。Windows 支持原生 PowerShell 的 gradlew.bat 与 Git Bash 的 bash gradlew，系统 WSL Bash 不属于此路径；指南提供显式工具链自检、空模板预热、构建安装及日志入口。

五分钟从工具链、模板、依赖缓存与可访问仓库准备完成后的第一个接入步骤开始，到一个目标成功和失败交互均完成；首次下载另记成本。指南与模板经三轮修订后，已由未参与实现者按文重演：安卓、网页、桌面三种目标各两种入口均在五分钟内完成。

### 仓库快速体验

以下 dev 命令运行本仓库源码示例；独立业务工程接入使用上面的接入指南与外部候选坐标。

先准备 JDK 21 与 Python 3。Android 需要 Android SDK 和一台已授权设备；Web 开发需要 Node.js 20 或更新版本。启动器检查工具、设备状态和端口，退出时只回收本次启动的进程，不关闭已有模拟器。iOS 继续暂停，不提供本轮启动入口。本工作区默认在 Windows 构建机运行下列命令；Mac 上只有用户明确要求本地构建时才设置 WBUILD_LOCAL=1。

    ./dev desktop
    ./dev web
    ./dev android

Web 启动器在 http://localhost:8080 提供 WasmGC 页面，需使用支持 WebAssembly GC 的浏览器；DUSK_WEB_PORT 可修改端口。Android 构建使用 SDK 37.2，当前依赖要求 compileSdk 至少为 37；运行最低版本为 Android 7.0（API 24）。Android 有多台设备时，用 ANDROID_SERIAL=<设备序列号> ./dev android 指定目标。.env.example 只是手动 shell 导出示例，启动器不自动读取。

演示页面可以分别触发初始、加载、成功、失败、重试与取消状态。数据来自真实 HTTP 测试夹具 `samples/http-fixture/server.py`，默认监听 18891/18892；桌面和 Android 示例分别使用 127.0.0.1:18891 与模拟器宿主地址 10.0.2.2:18891。Web 同源服务由 `samples/http-fixture/web.py` 提供，静态页面开发服务需代理 `/v1/` 与 `/metrics` 到夹具。夹具是开发工具，不进入库制品。

### 添加到业务项目

当前版本 0.1.0-alpha01 尚未发布到公共 Maven 仓库，下面的坐标仅在指定本地隔离候选仓库后可用。`samples/consumer` 是只按精确坐标解析的独立 Gradle 工程，包含 plain、Compose 和 state-only 三种消费者。

    dependencies {
        implementation("io.github.asasa868:dusk-starter:0.1.0-alpha01")
        // 仅需状态时可改为 dusk-state；starter 精确聚合 core/state/logging/network。
    }

业务层将状态放进 StateStore，用纯归约器将操作映射为状态变化与一次性事件；把网络或磁盘工作交给 CoroutineTask，并提供面向用户的错误映射：

    val store = StateStore(
        initialState = ScreenState(),
        parentScope = screenScope,
        reducer = Reducer<ScreenState, ScreenAction, ScreenEvent> { state, action ->
            reduceScreen(state, action)
        },
    )

    val loadTask = CoroutineTask<UserId, User>(
        parentScope = screenScope,
        execute = repository::load,
        mapFailure = { DuskFailure("用户资料加载失败", "profile_load_failed") },
    )

`StateStore`、`Reducer` 与 `CoroutineTask` 位于 `io.github.asasa868.dusk.state`，`DuskFailure` 位于 `io.github.asasa868.dusk.core`。先收集 store.effects 再派发操作。事件按活动收集者广播，不重播；没有收集者时丢弃，排队溢出丢最旧事件。状态流始终保留最新值。CoroutineTask.start 会先取消上次请求，并立即发布加载状态；新请求结果覆盖旧请求，异常由映射器转成 DuskFailure。调用 cancel 后状态为已取消；关闭对象或取消父作用域都会取消其子任务。close 与 dispatch、start、cancel 均为挂起函数，需在协程中调用。

`dusk-core` 不依赖 Compose 或 Ktor；`dusk-state` 不依赖网络；`dusk-network` 负责 Ktor 和序列化。Android 默认引擎为 OkHttp，Desktop JVM 为 CIO，浏览器为 Js。借用客户端由宿主配置和关闭，自建客户端由框架关闭。示例直接使用 Compose 标准状态收集，`dusk-compose` 不进入 starter；各平台应用壳与公共库制品分开。

### 当前支持边界

| 目标 | 已配置目标 | 验证范围 |
|---|---|---|
| Android | Android KMP library，minSdk 24 | 2026-12-14 本机实测 128 项 Android host tests 通过（macOS、JDK 21、Gradle 9.8.1）；Windows 构建机 APK 构建与 API34 模拟器仪器化旅程测试（10 个检查点）为上一轮记录，本轮未复跑 |
| iOS | arm64 真机与 arm64 模拟器 | 暂未完成验收；模拟器测试、framework 链接、应用构建与交互仍待验证 |
| Desktop | Kotlin/JVM 11 字节码 | 2026-12-14 本机实测 131 项 JVM 测试通过（macOS、JDK 21、Gradle 9.8.1）；Windows 分发目录构建与分发版六场景页面交互为上一轮记录，本轮未复跑 |
| Web | Kotlin/WasmGC 浏览器 | 2026-12-14 本机实测 132 项真实 Chrome 无头浏览器测试通过（macOS、JDK 21、Gradle 9.8.1）；Windows 开发构建与成功、失败、重试、取消页面交互为上一轮记录，本轮未复跑 |

上述 391 次测试执行（JVM 131、Android host 128、WasmGC 浏览器 132）为 2026-12-14 在 macOS、JDK 21、Gradle 9.8.1 下的实测结果，覆盖 core、state、logging、network、starter 与共享示例。上一轮 Windows 构建机记录为 Android host 89、Desktop JVM 92、Chrome 93，合计 274 次，并包含模拟器仪器化旅程与分发版页面交互；该组数字代表上一轮测试集，不与本轮混算。Android 与 Desktop 的页面交互仍只在 Windows 构建机的模拟器和分发版上各执行一轮，不代表实体设备或其它系统版本。Desktop 的 macOS/Linux 运行与各系统版本兼容性未完整验证。iOS 应用交互与最终验收仍暂停。

## 维护库

### 固定工具链

本轮受测组合固定 Kotlin 2.5.0、Gradle 9.8.1、AGP 9.4.1、Compose Multiplatform 1.13.0、kotlinx.coroutines 1.11.0、Ktor 3.6.2 与 kotlinx.serialization-json 1.13.0。协程因 Ktor 目标元数据要求从 1.10.2 升级；上一轮（2026-12-04）core/state/logging 完成 189 项三端回归，2026-12-14 对齐轮为 261 项（JVM 89、Android host 86、Chrome 86）。Gradle Wrapper 配置官方 distribution 的 SHA-256 校验。

首次运行：

    ./gradlew --version
    ./gradlew :dusk-core:allTests

### 测试与发布候选

    ./gradlew :dusk-core:allTests :dusk-core:assemble
    ./gradlew :dusk-core:publishAllPublicationsToIsolatedTestRepository :dusk-compose:publishAllPublicationsToIsolatedTestRepository -PduskTestRepository=/tmp/duskkmp-maven

发布任务只写入命令指定的本地目录，不会连接或上传到公共仓库。对外坐标应在从仓库外的干净 consumer 按精确坐标解析、并完成目标编译验证后再评估发布；公共发布仍需单独配置仓库与凭据。

alpha02 候选制品已由独立 `samples/consumer` 工程按精确坐标完成 JVM plain、Compose、state-only 运行及依赖检查；错误版本坐标、缺 JVM 变体和 starter 额外模块反例均被拒绝。Android/Wasm 候选变体元数据存在性已检查，未执行独立 Android/Wasm 消费者编译；iOS 未恢复。

库模块位于 `modules/` 下，如 `modules/dusk-core/`、`modules/dusk-state/`、`modules/dusk-logging/`、`modules/dusk-network/`；各模块的公共行为测试位于 commonTest，真实请求另有平台测试。Android host tests 已显式启用。示例位于 `apps/androidApp/`、`samples/iosApp/`、`apps/desktopApp/` 与 `apps/composeApp/`，共享界面和演示控制器不属于公共库制品。

### 安全边界

核心库不会读取凭据、写入用户数据、开启网络连接或记录请求参数。调用方必须将原始异常映射成适合展示的错误内容，并在页面或服务生命周期结束时关闭状态仓库与异步任务。构建只消费 Gradle、Maven 和 Android 官方依赖仓库；本仓库不保存签名材料、令牌或本机 SDK 路径。

反馈与缺陷报告请使用 GitHub Issues。提交前运行 ./gradlew :dusk-core:allTests :composeApp:jvmTest :composeApp:wasmJsBrowserTest :androidApp:assembleDebug，并在可用的 macOS/Xcode 环境运行 iOS framework 与 app 验证。
