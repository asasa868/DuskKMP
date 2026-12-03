# DuskKMP

DuskKMP 是一个面向 Android、iOS、Desktop JVM 与 Wasm 浏览器的 Kotlin Multiplatform 状态与异步任务库。首版提供窄小的共享状态仓库、操作归约、一次性事件、异步请求状态、错误映射、取消与作用域生命周期契约，并用同一个交互场景演示四端接入。

## 使用库

### 快速体验

先准备 JDK 21 或更新版本。Android 需要 Android SDK 和一台已授权设备；iOS 需要 Xcode 与可用的 iPhone 模拟器；Web 开发需要 Node.js 20 或更新版本。启动器会检查必需工具并在缺少环境时给出具体提示。

    ./dev desktop
    ./dev web
    ./dev android
    ./dev ios

Web 启动器在 http://localhost:8080 提供 WasmGC 页面，需使用支持 WebAssembly GC 的浏览器。Android 构建使用 SDK 37.2，当前依赖要求 compileSdk 至少为 37；运行最低版本为 Android 7.0（API 24）。Android 有多台设备时，用 ANDROID_SERIAL=<设备序列号> ./dev android 指定目标。iOS 有多个模拟器时，可用 SIMULATOR_UDID=<模拟器 UUID> ./dev ios 指定目标。

演示页面可以分别触发初始、加载、成功、失败、重试与取消状态。数据来自带固定延迟的演示仓库；失败按钮用于查看错误映射和恢复路径，不代表库内置网络能力。

### 添加到业务项目

当前版本 0.1.0-SNAPSHOT 尚未发布到公共 Maven 仓库，下面的坐标只在本地隔离仓库发布完成后可用，不可直接从 Maven Central 或 GitHub Packages 解析。

    dependencies {
        implementation("io.github.asasa868:dusk-core:0.1.0-SNAPSHOT")
        // 可选 Compose 接入：
        implementation("io.github.asasa868:dusk-compose:0.1.0-SNAPSHOT")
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
        mapFailure = { TaskFailure("用户资料加载失败", "profile_load_failed") },
    )

先收集 store.effects 再派发操作。事件按活动收集者广播，不缓存、不重播；没有收集者时事件会被丢弃。状态流始终保留最新值。CoroutineTask.start 会先取消上次请求，并立即发布加载状态；新请求结果覆盖旧请求，异常由映射器转成不带调用栈的 TaskFailure。调用 cancel 后状态为已取消；关闭对象或取消父作用域都会取消其子任务。close 与 dispatch、start、cancel 均为挂起函数，需在协程中调用。

库不包含平台上下文、导航、依赖注入、网络或数据库实现，也不要求 Compose。可选 dusk-compose 适配库提供 StateFlow 到 Compose State 的轻量桥接；composeApp 示例通过该适配接入共享界面。各平台应用壳与 dusk-core、dusk-compose 发布物分开。

### 当前支持边界

| 目标 | 已配置目标 | 验证范围 |
|---|---|---|
| Android | Android KMP library，minSdk 24 | Windows 打包机 APK 构建与 12 项 host tests 通过；此次 SDK 回归未重新执行设备交互 |
| iOS | arm64 真机与 arm64 模拟器 | 暂未完成验收；模拟器测试、framework 链接、应用构建与交互仍待验证 |
| Desktop | Kotlin/JVM 11 字节码 | Windows 分发包实际启动与初始、加载、成功、失败、重试、取消交互通过；核心 11 项与示例 3 项 JVM 测试通过 |
| Web | Kotlin/WasmGC 浏览器 | Windows 打包机 Wasm 开发构建、14 项浏览器测试及完整交互通过；不提供 JS 回退 |

Desktop 的 macOS 与 Linux 运行、各 Android 与 iOS 系统版本兼容性尚未完整验证；CI 已在远端执行，具体检查结果以对应提交的 GitHub Actions 为准。iOS 应用交互与最终验收仍暂停。WasmGC 浏览器支持以浏览器实际实现为准。

## 维护库

### 固定工具链

本仓库固定 Kotlin 2.5.0、Gradle 9.8.1、AGP 9.4.1、Compose Multiplatform 1.13.0、kotlinx.coroutines 1.10.2。版本是按 Kotlin Multiplatform 官方兼容表配套选择的。Gradle Wrapper 使用官方 9.8.1 distribution，并配置 SHA-256 校验。

首次运行：

    ./gradlew --version
    ./gradlew :dusk-core:allTests

### 测试与发布候选

    ./gradlew :dusk-core:allTests :dusk-core:assemble
    ./gradlew :dusk-core:publishAllPublicationsToIsolatedTestRepository :dusk-compose:publishAllPublicationsToIsolatedTestRepository -PduskTestRepository=/tmp/duskkmp-maven

发布任务只写入命令指定的本地目录，不会连接或上传到公共仓库。对外坐标应在从仓库外的干净 consumer 按精确坐标解析、并完成目标编译验证后再评估发布；公共发布仍需单独配置仓库与凭据。

隔离文件仓库的候选制品已在仓库外按精确坐标完成 JVM、Android、iOS Simulator arm64 与 Wasm 编译验证，另完成了 JVM 状态与任务行为及 Compose 适配器的运行检查。该结果不代表公共坐标可用，也不替代 iOS 最终链接或各平台应用运行验收。

源码位于 dusk-core/src/commonMain，跨平台行为测试位于 dusk-core/src/commonTest。Android 主机测试在 KMP Android target 中显式启用。四端示例位于 androidApp、samples/iosApp、desktopApp 与 composeApp，共享界面和演示控制器不属于公共制品。dusk-compose 是可选、独立发布的跨平台适配模块。

### 安全边界

核心库不会读取凭据、写入用户数据、开启网络连接或记录请求参数。调用方必须将原始异常映射成适合展示的错误内容，并在页面或服务生命周期结束时关闭状态仓库与异步任务。构建只消费 Gradle、Maven 和 Android 官方依赖仓库；本仓库不保存签名材料、令牌或本机 SDK 路径。

反馈与缺陷报告请使用 GitHub Issues。提交前运行 ./gradlew :dusk-core:allTests :composeApp:jvmTest :composeApp:wasmJsBrowserTest :androidApp:assembleDebug，并在可用的 macOS/Xcode 环境运行 iOS framework 与 app 验证。
