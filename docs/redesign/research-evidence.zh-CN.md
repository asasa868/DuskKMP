# DuskKMP 重新设计研究证据与核实边界

> 研究日期：2026-12-04（Asia/Shanghai）；阶段：E1。本文件记录本次实际读取、查询、产物检查及未执行内容；不能作为任何新模块已经实现、构建通过或公共发布的证明。

## 1. 范围、证据层级与文件入口

| 文件 | 可以直接引用的内容 |
|---|---|
| [capability-matrix.zh-CN.md](capability-matrix.zh-CN.md) | DuskMVX 模块、公开面规模、40 项能力取舍与当前 KMP 可行性；现有资产去留 |
| [architecture.zh-CN.md](architecture.zh-CN.md) | 单一项目级契约 D1：定位、五分钟接入、模块依赖图、初始化、数据/错误模型、迁移、发布设计及三个开放问题 |
| [roadmap.zh-CN.md](roadmap.zh-CN.md) | 逐版本目标、工作包、进入条件、可失败场景、门槛、不做、顺序与风险；iOS 暂停和 1.0 触发条件 |
| 本文件 | 实际命令、外部来源、版本/变体、历史 CI、核实与未核实边界 |

证据分级：**R**＝本地实际源码/配置读取；**M**＝发布仓库元数据或官方文档；**H**＝历史归档结果；**Q**＝本次只读远端查询；**T**＝本次实际运行行为测试。此次有 R/M/H/Q，**没有 T**。文档中的测试编号是未来验收设计，不是本次测试报告。

任务边界来自本次派发：事项 45 旧规划废止、事项 46 取消；DuskKMP 改为 Android/iOS/Desktop/Web 快速开发框架；不改实现、不改 DuskMVX、不提交、不推送、不打标签、不发布、不触发远端 CI、不恢复 iOS 最终验收。未重新查询或修改这些事项的远端状态。

## 2. 仓库基准与非本任务改动

| 仓库 | 本次读取的提交／初始状态 | 结论 |
|---|---|---|
| `/Users/macbook/LZQ/private_project/DuskKMP` | `9302f69128690b8c369c9659d9a830105475af62`；初始 `git status --short` 仅有未跟踪 `.claude/` | 43 个受跟踪文件，9 个提交；本轮只新增四份研究文档，保留既有 `.claude/` |
| `/Users/macbook/LZQ/private_project/DuskMVX` | `29d49fc03a790bdebf1431bcbe57cccb7c1406bf`；已有 app 构建文件/Manifest 修改与 statetask/test 未跟踪路径 | 仅读取；其他任务仍有新增未跟踪文档/脚本，因此不能声称整个工作树在研究期间绝对不变；本任务未向该仓写入 |

本轮观察到 DuskMVX 新增的 `docs/state-*.md`、`scripts/verify_state_task_prework.py` 等属于其他并发工作，没有纳入本研究的现有能力规模，也未编辑。统计以 `git ls-files` 和提交基准限定，避免把旁边任务进行中的方案当已发布能力。未读取 local.properties、签名文件、令牌或完整私密 Gradle 属性；仅按字段筛选公开坐标与版本。

### 2.1 DuskKMP 九个提交（仅事实）

| 提交 | 提交主题 | 不能从中推出的结论 |
|---|---|---|
| `4fc42c5` | build: 初始化跨平台工程与构建工具链 | 不代表已有完整框架 |
| `1dc3e63` | feat(core): 实现共享状态仓库与异步任务契约 | 不决定新框架必须保留所有现有实现 |
| `824b4db` | feat(compose): 新增状态流界面适配库 | 适配器实际只转调 collectAsState，不代表生命周期集成 |
| `489fe1a` | feat(samples): 添加四端示例与开发启动器 | 四个壳存在不等于四端新能力验收通过 |
| `5eeec23` | docs: 说明库接入方式与首版验证边界 | 旧定位不作为本次路线图前提 |
| `7747cf1` | ci: 添加跨平台测试与构建检查 | CI 配置存在不等于测试非空 |
| `054b515` | chore(license): 添加开源许可与版权声明 | 不代表发布制品与来源审查已完成 |
| `d4250d7` | fix(ci): 避免安装已移除的安卓旧工具包 | 只修复对应 CI 环境故障 |
| `9302f69` | docs: 更新远端检查状态并保留苹果端验收边界 | 不能把历史苹果端构建转换成最终交互验收 |

## 3. 本地源码证据索引

路径前缀 `MVX`、`KMP` 分别对应第 2 节两个绝对仓库路径。

| 编号 | 读取位置 | 已核实事实 |
|---|---|---|
| R01 | `MVX/settings.gradle.kts:3–8`；`dawn/build.gradle.kts:93–132` | 根工程五个声明模块；公开运行库暴露多项 Android/JVM 依赖 |
| R02 | `MVX/dawn/src/main/java/com/lzq/dawn/DuskMVX.kt:9–24`；`DawnConfiguration.kt:22–51`；`DawnPlugins.kt:9–32` | 当前存在 Core/Logging 有限插件入口、配置校验、冻结和快照；不是仅有旧式初始化 |
| R03 | `MVX/dawn/src/main/java/com/lzq/dawn/DawnInitializationRuntime.kt:23–49`；`base/app/ModuleApplicationProxy.kt:29–72` | 初始化补偿与 ServiceLoader 是两个不同机制；自动模块生命周期仍依赖 Android/JVM |
| R04 | `MVX/dawn/src/main/java/com/lzq/dawn/network/DawnNetWork.kt:25–116`；`network/core/IResponseCode.kt:13`；`IResponseEnvelopeParser.kt:13` | Retrofit/OkHttp 网络层与可替换业务信封解析；迁到 KMP 必须重做实现/公开边界 |
| R05 | `MVX/dawn/src/main/java/com/lzq/dawn/sseClient/SseClient.kt:29–51,87–143`；`webSocket/WebSocketClient.kt:33–50,107–142` | SSE 冷流、连接重试/取消及 WebSocket 连接关闭路径存在，类型依赖 OkHttp/JVM |
| R06 | `MVX/dawn/src/main/java/com/lzq/dawn/mvi/view/v/BaseMviViewModel.kt:30–83`；`AcknowledgedIntentFlow.kt:23–26,63–78`；`mvvm/vm/BaseMvvmViewModel.kt:29–38,89–140` | 当前 MVI 已有消费确认实现，不能照抄旧说明中的 DROP_LATEST 结论；MVVM 仍暴露 LiveData/RxJava |
| R07 | `MVX/dawn/src/main/java/com/lzq/dawn/room/DawnRoom.kt:20–53,118`；`DawnDatabaseManager.kt:27` | 现有数据库注册按 JVM Class 和 Android Room 管理，不是 KMP 数据库实现 |
| R08 | `MVX/dawn/src/main/java/com/lzq/dawn/util/**` 的 73 个受跟踪源码文件；逐组入口见能力矩阵 | 工具覆盖设备、文件、日志、时间、加密、Toast、通知、网络、线程等；未找到通用 PermissionUtils 或键值存储公开入口 |
| R09 | `MVX/dawn/src/main/java/com/lzq/dawn/util/network/LocalNetworkPermission.kt:14–31`；`util/notification/NotificationUtils.kt:107`；`dawn/src/main/AndroidManifest.xml:4–15` | 权限是功能内检查；Manifest 未向所有使用者注入危险权限大全 |
| R10 | `MVX/auto-service-ksp/src/main/java/com/dusk/auto_service_ksp/AutoServiceProcessor.kt:27–88` | 聚合注解与多轮处理，输出 META-INF/services 资源；不能直接用作 Native/Wasm 发现机制 |
| R11 | `MVX/gradle.properties:27–31`；`dawn/build.gradle.kts:150–162,378–405`；`dawn/api/dawn.api:1–3066`；`auto-service-ksp/api/auto-service-ksp.api:1–13` | 配置版本 1.1.0，目标坐标 io.github.asasa868:Dusk；处理器为 ksp classifier；已有 ABI 快照与比较任务 |
| R12 | `MVX/README.md:29–37,49–65,94`；`jitpack.yml:12–13` | README 记载公开 JitPack 1.1.0，消费坐标 com.github.asasa868:DuskMVX；Central 是待核实目标；内部 JitPack 构建 group/artifact 不等于用户应声明的模块坐标 |
| R13 | `KMP/settings.gradle.kts:18`；`build.gradle.kts:10–12`；`gradle/libs.versions.toml:1–17`；`gradle/wrapper/gradle-wrapper.properties:3–4` | 当前五模块、group io.github.asasa868、版本 0.1.0-SNAPSHOT；Kotlin 2.5.0／AGP 9.4.1／Compose 1.13.0／coroutines 1.10.2／Gradle 9.8.1 |
| R14 | `KMP/modules/dusk-core/src/commonMain/kotlin/io/github/asasa868/dusk/core/Store.kt:16–65` | StoreUpdate、Reducer、StateStore；状态热流；effect 无重放；锁内 emit 需要专门并发/重入验收 |
| R15 | `KMP/modules/dusk-core/src/commonMain/kotlin/io/github/asasa868/dusk/core/AsyncTask.kt:18–45,48–105` | AsyncState、TaskFailure、CoroutineTask；generation 保护、取消和错误映射；本轮未实测 |
| R16 | `KMP/modules/dusk-compose/src/commonMain/kotlin/io/github/asasa868/dusk/compose/StateFlowCompose.kt:8–10`；`modules/dusk-compose/build.gradle.kts:32–39` | 单一 Compose 别名；依赖 core/runtime，无自有测试源码 |
| R17 | `KMP/modules/dusk-core/src/commonTest/kotlin/io/github/asasa868/dusk/core/StateStoreTest.kt:16–65`；`CoroutineTaskTest.kt:21–124`；`src/androidHostTest/kotlin/io/github/asasa868/dusk/core/AndroidHostStoreTest.kt:8`；`apps/composeApp/src/commonTest/kotlin/io/github/asasa868/dusk/samples/compose/DemoReducerTest.kt:8–29` | 4 个 Store common 用例、7 个 Task common 用例、1 个 Android host 用例、3 个示例 reducer 用例；未覆盖新框架和所有并发边界 |
| R18 | `KMP/apps/composeApp/src/commonMain/kotlin/io/github/asasa868/dusk/samples/compose/DemoPresenter.kt:59–81`；`App.kt:39–70` | 目前是 delay＋常量数据示例，不能称 HTTP 已实现 |
| R19 | `KMP/apps/androidApp/src/main/kotlin/io/github/asasa868/dusk/samples/android/MainActivity.kt:8–12`；`apps/desktopApp/src/main/kotlin/io/github/asasa868/dusk/samples/desktop/Main.kt:8–11`；`apps/composeApp/src/wasmJsMain/kotlin/io/github/asasa868/dusk/samples/compose/Main.kt:6–7`；`src/iosMain/kotlin/io/github/asasa868/dusk/samples/compose/MainViewController.kt:6` | 四端宿主都接同一个共享 App；平台外壳可复用 |
| R20 | `KMP/dev:39–80`；`.github/workflows/ci.yml:11–63`；`samples/iosApp/iosAppUITests/DuskKMPAppUITests.swift:3–16` | 启动器含四端入口；CI iOS job 是模拟器测试/链接/构建，未执行这个 UI 测试；UI 源码存在不算运行通过 |

### 3.1 规模口径与可重算结果

统计只读 `git ls-files` 输出，排除 build 和未跟踪文件；源码行数为文件物理行数，包含注释/空行。API 类型计数使用接口快照的顶层 `public ... {` 块，成员计数使用制表符开头的 `public` 条目，含合成接口。

| 范围 | 数量 |
|---|---|
| DuskMVX 全仓受跟踪路径 | 688 |
| dawn 生产 Kotlin/Java | 143 文件，28,431 行 |
| util | 73 文件，23,025 行 |
| network／base／mvi／mvvm | 14／13／9／7 文件，775／701／518／377 行 |
| SSE／WebSocket | 3／4 文件，269／387 行 |
| dawn API dump | 3,066 行，218 类型块，2,380 成员条目 |
| dump 细分 | facade 27/307；base 23/92；databinding 2/12；mvi 10/33；mvvm 10/24；network 17/59；room 7/106；sseClient 10/59；tools 3/13；util 92/1548；view 9/52；webSocket 8/75（类型/成员） |
| MVX 普通测试源码／testCandidate 源码 | 221／74 个 Kotlin/Java 文件，**全仓口径**，不是已运行用例数 |
| KMP 受跟踪文件／Kotlin 文件 | 43／13；其中核心 5、Compose 适配器 1、共享示例 5、两个应用壳各 1 |

`MVX/CLAUDE.md` 的旧版本、无测试、旧 MVI 和 Toast 说明被视为过时文字；未修改该文件。DuskKMP README 对 iOS 的旧支持表与后续 CI 记录也分开解释，不用一处历史文字覆盖另一处事实。

## 4. 历史 CI 与本次远端只读查询

### 4.1 已有归档（H）

`KMP/.claude/workflow/evidence/initial-push-20261204/ci-47230737138-final.json` 记录：head 为 `9302f69128690b8c369c9659d9a830105475af62`，status=completed，conclusion=success；common-and-wasm、android、desktop、ios 四个 job 均 success。完成时间为 `2026-12-03T23:59:00Z` 附近，即上海时间 **2026-12-04**，不要误写成“12 月 3 日完成上海时间验收”。

| job | 实际命令范围 | 不能代替的验收 |
|---|---|---|
| common-and-wasm | 核心/适配/共享示例的 JVM、Wasm 与浏览器测试任务 | 无源码任务不能算有测试；不覆盖真实 HTTP、WebSocket、SSE |
| android | 三模块 host test 与 Android APK 构建 | 不是 ARTEMIS 设备 UI 验收 |
| desktop | desktopApp:test、compileKotlin | 历史日志 `ci-47230737138-desktop.log:240–243` 明确测试 NO-SOURCE，不能称桌面 UI 测试通过 |
| ios | 模拟器单测、framework 链接、xcodebuild build | 没有 xcodebuild test，不等于 UI 交互或最终验收 |

适配库空测试进一步见 `ci-47230737138-common-and-wasm.log:407,434`。历史归档的 `E5-归档.md:28–31` 也明确不把空测试当通过、iOS 最终交互暂停。

### 4.2 本次远端查询（Q）

实际执行 `gh api repos/asasa868/DuskKMP/actions/runs/47230737138 --jq '{id,status,conclusion,head_sha,created_at,updated_at,html_url}'`，返回：

- id：47230737138；status：completed；conclusion：success。
- head_sha：`9302f69128690b8c369c9659d9a830105475af62`。
- created_at：`2026-12-03T23:48:46Z`；updated_at：`2026-12-03T23:59:01Z`。
- 来源：<https://github.com/asasa868/DuskKMP/actions/runs/47230737138>。

`git ls-remote --heads origin main` 返回同一 SHA；`git ls-remote --tags origin` 返回空列表。此处仅核对本次查询时的 main 和标签，没有触发/重跑 CI、创建标签或修改远端。DuskMVX 公共 JitPack 字节未在本轮重新下载或运行，README 的既有发布记录只算 R12 文献证据，不算本轮独立发布验证。

## 5. 当前稳定版本与发布变体查询（M）

### 5.1 查询方法

通过 Python `urllib.request.urlopen` 只读 GET Maven Central/Google Maven 的 `maven-metadata.xml` 和指定版本 `.module`，每个响应读取上限 1–2 MB，不下载 JAR/AAR/KLIB、Gradle distribution 或 SDK。稳定版本按纯数字 semver 过滤，排除 alpha/beta/rc/EAP/兼容后缀；不能直接用 `<release>` 字段，因为它也可能是预发布或兼容变种。

下表版本是**研究日查询到的稳定候选**，不等于整套依赖已互相兼容。`lastUpdated` 是仓库元数据更新时间，不是该版本正式发布日期。

| 编号 | 组件／查询坐标 | 稳定版本／元数据 lastUpdated | 对当前工程的处理 |
|---|---|---|---|
| V01 | `io.ktor:ktor-client-core`、client-cio/client-js/client-engine-defaults/client-websockets | 3.6.2；20261126143925 | 网络新能力候选；根模块、CIO、Js、WebSockets 均核实 WasmJs；Darwin/OkHttp 功能面结合 S01，仍待消费者运行 |
| V02 | `com.squareup.okhttp3:okhttp`；`com.squareup.retrofit2:retrofit` | 5.5.1／20261022124600；3.0.0／20250515163423 | OkHttp 根 `.module` 仅 Android/JVM 与 common，不提供 Native/Wasm；仅平台实现使用 |
| V03 | `org.jetbrains.kotlinx:kotlinx-serialization-json` | 1.13.0；20261111185449 | JSON 候选，根变体含 JVM/Native/JS/WasmJs；编译插件跟 Kotlin，同名运行库版本独立 |
| V04 | `androidx.room:room-runtime` | 2.8.5；20260909171146 | Android/JVM/Native；指定版本 `.module` 无 JS/Wasm，不能全端强制引入 |
| V05 | `app.cash.sqldelight:runtime`、`web-worker-driver` | 2.4.1；20261006150122 | 两个指定版本均含 WasmJs；GitHub latest release 也为 2.4.1，发布日期 2026-10-06；Worker/NPM/持久化待实测 |
| V06 | `androidx.datastore:datastore-preferences`，另核 core/preferences-core | 1.3.0；20261021170535 | **外层 preferences 无 Web；core/preferences-core 有 JS 与 WasmJs**。默认选后两者的明确能力，不误读根包装坐标 |
| V07 | `com.russhwolf:multiplatform-settings` | 1.3.0；20241129205845 | 版本虽旧仍是查询结果；根变体含 WasmJs/WasmWasi；固定标签文档确认 StorageSettings |
| V08 | `com.squareup.okio:okio` | 3.18.2；20260904202127 | 根变体含 Android/JVM 使用的 JVM、Native、JS、WasmJs/WasmWasi；变体不证明浏览器任意文件系统可用 |
| V09 | `org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose` | 2.11.0；20260714105623 | 官方 CMP 集成文档同版本；含 WasmJs 和本项目主要目标 |
| V10 | `org.jetbrains.compose:compose-gradle-plugin` | 1.13.0；20261201125619 | 与当前仓一致；不能据此删掉 Web Beta 风险 |
| V11 | `org.jetbrains.kotlin:kotlin-gradle-plugin` | 2.5.0；20261202085914 | 与当前仓一致；本轮未运行编译器/兼容测试 |
| V12 | `org.jetbrains.kotlinx:kotlinx-coroutines-core`；`kotlinx-datetime` | 1.11.0／20260508122950；0.8.0／20260507142927 | 当前 coroutines 为 1.10.2；未来若依赖要求升级需重跑行为测试。datetime 的 release 含 0.6.x-compat 后缀，稳定主线筛为 0.8.0 |
| V13 | Google 上游 `androidx.lifecycle:lifecycle-runtime` | 稳定 2.11.1；metadata 同时含 2.12.0-alpha07；20261202170754 | 与 JetBrains 的 2.11.0 分开记录；不能把上游最新版号直接替换 CMP 坐标并假定 Wasm 支持一致 |

### 5.2 版本来源地址

以下 URL 是实际只读请求的入口；变体清单来自对应版本 module，而非库宣传语。

| 编号 | 元数据来源 | 额外核实的 module／固定版本来源 |
|---|---|---|
| V01 | <https://repo.maven.apache.org/maven2/io/ktor/ktor-client-core/maven-metadata.xml> | <https://repo.maven.apache.org/maven2/io/ktor/ktor-client-core/3.6.2/ktor-client-core-3.6.2.module>；同组 client-cio/client-js/client-engine-defaults/client-websockets 的 3.6.2 module |
| V02 | <https://repo.maven.apache.org/maven2/com/squareup/okhttp3/okhttp/maven-metadata.xml>；<https://repo.maven.apache.org/maven2/com/squareup/retrofit2/retrofit/maven-metadata.xml> | <https://repo.maven.apache.org/maven2/com/squareup/okhttp3/okhttp/5.5.1/okhttp-5.5.1.module> |
| V03 | <https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-serialization-json/maven-metadata.xml> | <https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-serialization-json/1.13.0/kotlinx-serialization-json-1.13.0.module> |
| V04 | <https://dl.google.com/dl/android/maven2/androidx/room/room-runtime/maven-metadata.xml> | <https://dl.google.com/dl/android/maven2/androidx/room/room-runtime/2.8.5/room-runtime-2.8.5.module> |
| V05 | <https://repo.maven.apache.org/maven2/app/cash/sqldelight/runtime/maven-metadata.xml> | <https://repo.maven.apache.org/maven2/app/cash/sqldelight/runtime/2.4.1/runtime-2.4.1.module>；<https://repo.maven.apache.org/maven2/app/cash/sqldelight/web-worker-driver/2.4.1/web-worker-driver-2.4.1.module>；<https://api.github.com/repos/sqldelight/sqldelight/releases/latest> |
| V06 | <https://dl.google.com/dl/android/maven2/androidx/datastore/datastore-preferences/maven-metadata.xml> | <https://dl.google.com/dl/android/maven2/androidx/datastore/datastore-core/1.3.0/datastore-core-1.3.0.module>；<https://dl.google.com/dl/android/maven2/androidx/datastore/datastore-preferences-core/1.3.0/datastore-preferences-core-1.3.0.module>；外层 datastore-preferences 同版 module 也已读取 |
| V07 | <https://repo.maven.apache.org/maven2/com/russhwolf/multiplatform-settings/maven-metadata.xml> | <https://repo.maven.apache.org/maven2/com/russhwolf/multiplatform-settings/1.3.0/multiplatform-settings-1.3.0.module> |
| V08 | <https://repo.maven.apache.org/maven2/com/squareup/okio/okio/maven-metadata.xml> | <https://repo.maven.apache.org/maven2/com/squareup/okio/okio/3.18.2/okio-3.18.2.module> |
| V09 | <https://repo.maven.apache.org/maven2/org/jetbrains/androidx/lifecycle/lifecycle-runtime-compose/maven-metadata.xml> | <https://repo.maven.apache.org/maven2/org/jetbrains/androidx/lifecycle/lifecycle-runtime-compose/2.11.0/lifecycle-runtime-compose-2.11.0.module> |
| V10 | <https://repo.maven.apache.org/maven2/org/jetbrains/compose/compose-gradle-plugin/maven-metadata.xml> | 以官方兼容表交叉核对，不在本轮下载插件 |
| V11 | <https://repo.maven.apache.org/maven2/org/jetbrains/kotlin/kotlin-gradle-plugin/maven-metadata.xml> | 同上 |
| V12 | <https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-core/maven-metadata.xml>；<https://repo.maven.apache.org/maven2/org/jetbrains/kotlinx/kotlinx-datetime/maven-metadata.xml> | 仅稳定版本元数据；本轮未新增/升级依赖 |
| V13 | <https://dl.google.com/dl/android/maven2/androidx/lifecycle/lifecycle-runtime/maven-metadata.xml> | 仅上游元数据，不替代 V09 的跨平台变体证据 |

## 6. 官方来源登记（查询日均为 2026-12-04）

| 来源 | 地址 | 用于哪些判断／核实限制 |
|---|---|---|
| S01 Ktor 引擎 | <https://ktor.io/docs/client-engines.html> | 当前文档显示 3.6.2；CIO 已含 JS/WasmJs，HTTP/1.x；Darwin、OkHttp 等按平台与功能选择。引擎变体存在不等于所有功能一致 |
| S02 Ktor SSE | <https://ktor.io/docs/client-server-sent-events.html> | SSE 在 client-core；支持配置重连；不自行推断业务 exactly-once |
| S03 Ktor WebSockets | <https://ktor.io/docs/client-websockets.html> | 插件、会话与引擎限制，OkHttp 的 ping 配置不同 |
| S04 OkHttp 官方源码说明 | <https://raw.githubusercontent.com/square/okhttp/master/README.md> | Android/Java 要求和根 KMP 坐标选择说明；主分支示例版本不是最新稳定版本来源，版本以 V02 为准 |
| S05 Kotlin Serialization | <https://github.com/Kotlin/kotlinx.serialization> | 编译插件和无反射序列化模型；具体 Wasm 支持由 V03 指定版本元数据交叉确认 |
| S06 Room KMP | <https://developer.android.com/kotlin/multiplatform/room> | 公共 DAO 与平台数据库构建器；Android 特定 API 不自动变成 KMP 公共面；无 Web 能力承诺 |
| S07 SQLDelight Web | <https://sqldelight.github.io/sqldelight/latest/js_sqlite/>；<https://raw.githubusercontent.com/sqldelight/sqldelight/master/README.md> | 异步 web-worker-driver、generateAsync、Worker 配置；文档示例仍有 2.4.0，当前稳定 2.4.1 以 V05 为准；未实测 NPM/SQLite worker |
| S08 DataStore KMP | <https://developer.android.com/kotlin/multiplatform/datastore> | 当前正文使用 1.3.0 core 系列，提供 Android/iOS/JVM/WebLocalStorage/WebSessionStorage；明确 Web 代码也用于 wasmJsMain |
| S09 Settings 固定标签 | <https://raw.githubusercontent.com/russhwolf/multiplatform-settings/v1.3.0/README.md> | 各平台实现名；StorageSettings 使用 Web Storage，包含 WasmJS；不能从 Native Settings 推断安全存储 |
| S10 Okio 官方仓库说明 | <https://raw.githubusercontent.com/square/okio/master/README.md> | 说明字节/输入输出库职责；平台变体由 V08 确认，具体浏览器系统文件能力未核实 |
| S11 Compose 生命周期 | <https://www.jetbrains.com/help/kotlin-multiplatform-dev/compose-lifecycle.html> | 明确 org.jetbrains.androidx.lifecycle 2.11.0；Desktop Main dispatcher；Wasm 不保证 DESTROYED，平台映射不同 |
| S12 CMP 兼容版本 | <https://www.jetbrains.com/help/kotlin-multiplatform-dev/compose-compatibility-and-versioning.html> | 当前文档列 CMP 1.13.0 和系统范围；Compose compiler 插件应与 Kotlin 插件同版；本工程不因此自动降低 API 要求 |
| S13 平台稳定级别 | <https://kotlinlang.org/docs/multiplatform/supported-platforms.html> | Android/iOS/Desktop 稳定；Kotlin/Wasm 及对应 Compose Web 标 Beta，不能宣传所有平台同等稳定 |
| S14 Android 权限 | <https://developer.android.com/training/permissions/requesting> | 按资源与具体运行时/特殊权限处理，不建立万能跨端请求函数 |
| S15 Web 权限规范 | <https://www.w3.org/TR/permissions/> | 查询时页面为 2026-10-26 Working Draft；浏览器有 powerful features 授权模型，不能称 Web 无运行时权限；规范不是本仓跨浏览器实测 |
| S16 Apple 隐私与授权说明 | <https://developer.apple.com/tutorials/data/documentation/uikit/protecting-the-user-s-privacy.md>；<https://developer.apple.com/tutorials/data/documentation/avfoundation/requesting-authorization-to-capture-and-save-media.json> | 原网页要求 JavaScript，改读官方 Markdown/JSON 成功；核实按需申请、用途说明及拒绝后降级；摄像头/麦克风在 iOS 与 macOS 也要授权。未逐一核实全部资源/系统版本，也未运行任何 iOS/macOS 授权场景 |
| S17 Kotlin 时间 API | <https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.time/-clock/> | 当前文档选 2.5，建议 Clock 注入以便确定性测试；不混用墙钟与单调计时 |
| S18 KMP 发布结构 | <https://www.jetbrains.com/help/kotlin-multiplatform-dev/multiplatform-publish-lib-setup.html> | 根 publication 与目标 publication、Android 额外配置、宿主约束；精确后缀以候选 manifest 为准 |
| S19 Central 要求 | <https://central.sonatype.org/publish/requirements/> | 发布元数据、源码/文档、校验与签名要求；本轮没有设置账户、认证或执行上传 |

对正文只做必要概述，没有复制第三方实现、文档大段文本或发布配置。官方页面和主分支会变化；实现前需重查选定版本，不能将本研究日快照视为永久支持保证。

## 7. 实际执行的只读命令与工具

### 7.1 流程入口

实际读取 Orca CLI 与 orchestration 技能；使用本会话提供的可执行文件 `/Applications/Orca.app/Contents/Resources/bin/orca`，没有启动子代理。执行以下三脚本后读取 `~/.claude/workflow/README.md`、E1 底板和 E1 模板，将四份用户指定文档作为同一设计包，不另建项目规范文件。

```text
bash /Users/macbook/.claude/workflow/scripts/scene-check.sh /Users/macbook/LZQ/private_project/DuskKMP
bash /Users/macbook/.claude/workflow/scripts/scene-resolve.sh
bash /Users/macbook/.claude/workflow/scripts/memory-review.sh
```

结果：项目场景为 DuskKMP；scene-check 报 `design-to-ui-workflow 1.8.0` 技能缺失；本任务不依赖该 UI 技能，因此不修改 harness 或场景配置，继续只读研究。memory-review 列出其他项目 `duola-server-storage-budget.md` 超过 90 天（输出 129 天），不修改该记录。

### 7.2 仓库与源码取证

以下命令在 KMP 工作目录实际执行；长输出均限定范围，不对外输出凭据。

```text
pwd
ls -la
ls -ld .codegraph ../DuskMVX/.codegraph
git status --short
git rev-parse HEAD
git -C ../DuskMVX status --short
git -C ../DuskMVX rev-parse HEAD
git log --oneline --all -12
git log --format='%h %s' -9
git -C ../DuskMVX ls-files
git diff --numstat
git -C ../DuskMVX diff --numstat
rg --files modules/dusk-core modules/dusk-compose apps/composeApp apps/androidApp apps/desktopApp samples .github gradle
rg --files ../DuskMVX/dawn/src/main ../DuskMVX/auto-service-ksp/src/main
rg -n -e '^PUBLISH_(GROUP_ID|ARTIFACT_ID|VERSION)=' ../DuskMVX/gradle.properties
rg -n -e 'SharedPreferences' -e 'MMKV' -e 'DataStore' ../DuskMVX/dawn/src/main
rg -n -e '@Test' -e '^    fun ' -e '^    public fun' modules/dusk-core/src apps/composeApp/src/commonTest
```

DuskKMP 无 `.codegraph/`，使用精确搜索与带行号读取；DuskMVX 有索引，**先执行** `codegraph_explore(projectPath=/Users/macbook/LZQ/private_project/DuskMVX, query=RootApplication ModuleApplicationProxy DawnBridge DawnNetWork BaseMviViewModel BaseMvvmViewModel DawnSseClient WebSocket AutoServiceProcessor, maxFiles=10)`，再按未覆盖文件做目标读取。没有初始化/重建索引或升级工具。服务提示可升级，未执行升级。

实际使用 `nl -ba <目标文件>`、`sed -n <行范围>`、Python `Path.read_text()` 读取第 3 节文件及局部历史 CI 归档；未遍历或复制私密配置。规模脚本使用 `subprocess.check_output(['git','ls-files'], cwd=仓库)`，按源码后缀与 `dawn/src/main/` 过滤，读取物理行数，用正则计数 API dump 的公开块和成员；详细结果见 3.1。

### 7.3 公共文档与元数据

通过网页搜索/打开官方页面作入口，并用只读 Python 请求获取第 5、6 节地址的实际响应；并发仅为同一 worker 内的独立 HTTP 读取，没有派发其他代理。使用 ElementTree 解析 Maven XML、JSON 解析 `.module` 的 `variants` 与 `org.jetbrains.kotlin.platform.type/native.target`，仅输出摘要；没有下载二进制或向项目加依赖。

明确记录失败与恢复，避免把猜测写成核实：

- 一次本地统计脚本出现括号错误、一次 rg 正则转义错误、一次工具编排字符串语法错误；无写操作，修正后重新执行得到 3.1 的计数，不使用失败输出作证据。
- 探索 `orca terminal run --help` 返回命令不存在；未执行任何 run 操作，后续仅使用文档支持的 create/read/close。
- 旧 Okio 站点 `square.github.io/okio/multiplatform/`、`file_system/` 和旧 OkHttp 站点本次返回 404；改读官方 GitHub README 和指定版本元数据。Okio README 当前链接到新的官方站点，但未据此承诺完整浏览器文件支持。
- Settings 标签 URL 不带 `v` 返回 404，改用实际可访问的 `v1.3.0`；没有因此推断库版本不存在。
- SQLDelight `2.4.1/js_sqlite/` 返回 404，改读 latest 文档并用固定版本 module/官方 release 确认 2.4.1；文档示例与实际最新版本分别记录。
- 旧 Kotlin 发布文档地址返回 404，改用 JetBrains 当前 KMP 文档的实际入口 S18。
- 探测假设的 `androidx.datastore:datastore-storage-web:1.3.0` 返回 404，**没有采用这个依赖**；Web 能力的证据是实际存在的 core/preferences-core 和官方文档。
- Apple 原始网页提示需要 JavaScript，后续改读官方 Markdown 与 AVFoundation 的 JSON 正文，成功核实通用授权及 iOS/macOS 摄像头/麦克风授权要求；其他资源和全部系统版本仍待逐项实施验证，未把原先的 200 空正文当核实。

### 7.4 实时窗口与清理

创建一个 Orca 可见终端运行 `git status --short && git log --oneline --all -12`，标题为“DuskKMP 重新设计只读取证”，句柄 `term_64ae7446-87fd-4d8b-a48a-46137b34d584`；读取状态确认命令已退出。交付前尝试 close 返回 `terminal_handle_stale`，随即只读查询 `terminal list --worktree path:/Users/macbook/LZQ/private_project/DuskKMP --json`，确认本地该工作区终端数为 0，原终端已不在运行清单，无须关闭任何其他资源。研究未启动构建、运行服务、模拟器、设备任务、浏览器调试、持久轮询或后台 agent，也未创建临时脚本/下载目录；HTTP 查询进程均等待结束。保留本四份用户明确要求的文档作为成果。

## 8. 已核实、未核实与设计推断

| 状态 | 清单 |
|---|---|
| 已核实 R | 两仓模块/受跟踪文件、公开接口快照、具体入口与平台耦合、现存状态与适配器实现、测试源码数量、CI 命令、示例 delay 数据、启动器行为、DuskMVX 最小插件与 KSP 资源方式 |
| 已核实 H/Q | 9 个提交、指定 CI run 和对应 SHA/结果；远端 main 同 SHA，查询时无标签；空测试与 iOS 最终验收边界 |
| 已核实 M | 指定稳定版本 metadata、关键 `.module` 目标、Ktor SSE/WS 文档、DataStore core 的 Web/Wasm、Room 缺 Web、SQLDelight/Settings Wasm 变体、Lifecycle/CMP 文档、发布结构 |
| 尚未核实 T | 候选库组合的完整解析与构建、全部平台实际网络/存储/权限/线程/文件/UI 行为、StateStore 风险复现、五分钟接入、内存/资源长期运行、版本迁移、API/ABI 兼容 |
| 明确未执行 | Gradle/Xcode 构建或测试、安装/真机操作、iOS 恢复、依赖升级、发布候选二进制、公共 Issue/PR、CI 触发、commit/push/tag/publish、远端设置/凭据修改 |
| 设计推断 | 模块拆分、默认引擎/存储选择、框架实例模型、现有资产改造方案、版本序列、1.0 标准；这些是基于证据的建议，不是现仓能力 |

## 9. 文档门禁与最终可审结果

本轮门禁采用至少 ★★，已实际执行：四个指定文件非空、文内交叉链接存在、11 个版本章节齐全、代码围栏成对；矩阵 **40 项且编号唯一**，路线图 **46 个未来可失败场景且编号唯一**。首轮核对 **184 处本地文件/行号引用，错误为零**；补充发布渠道和 Apple 来源后核对 **190 处，错误为零**，最终工具支撑类型补充后核对 **195 处，错误为零**。敏感字段样式检查无命中；人工复核所有“通过/已发布”表述，分别标清历史记录、研究提案和未来门禁。`git diff --exit-code` 返回 0，暂存区无文件，四份文档未跟踪；本轮没有创建门禁脚本或 CI。

最终建议：首批只建 core/state/logging/network/starter 与可选 compose，状态内核审查后改造，主示例改真 HTTP；0.2 再引入 lifecycle/storage，SSE 与 WebSocket 分版稳定，平台工具按实际需要引入。保留三项 owner 决策在架构第 9 节；iOS 恢复不是本轮默认动作。
