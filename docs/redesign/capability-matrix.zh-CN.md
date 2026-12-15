# DuskMVX → DuskKMP 能力矩阵与优先级

> 研究基准：2026-12-04；阶段：E1 方案设计；状态：提案，尚未批准实施。目标是 Android、iOS、Desktop JVM、浏览器四端快速开发框架。当前 iOS 最终验收暂停；本文的可行性不等于运行验证。旧状态库路线图、事项 45 的规划及事项 46 不作为设计依据。

## 1. 阅读约定与证据边界

- `MVX/` 指 `/Users/macbook/LZQ/private_project/DuskMVX/`，读取时提交为 `29d49fc03a790bdebf1431bcbe57cccb7c1406bf`。该仓已有其他任务的未提交改动；本研究只统计受跟踪的框架生产源码与接口快照，不把其他任务新增示例当作既有框架能力。
- `KMP/` 指当前仓库，基准提交为 `9302f69128690b8c369c9659d9a830105475af62`。本轮只新增 `docs/redesign/` 下的文档。
- 本地证据采用 `路径:行号`；外部证据编号 `Sxx`、元数据编号 `Vxx` 的地址、日期和核实层级统一见 [研究证据](research-evidence.zh-CN.md)。
- 可移植性分类：**A**＝纯 JVM 思路可移植，但 Java 标准库调用仍须替换；**B**＝Android 专属，保留能力需平台适配或 `expect/actual`；**C**＝实现模型需重写；**D**＝建议不做。一个能力可同时标记多个分类。纯 JVM 并不等于能直接编译到 Native/Wasm。
- 优先级：**P0** 为最小框架闭环；**P1** 为高频公共基础能力；**P2** 为按场景引入的可选模块；**P3** 为候选池，满足独立需求再立项；**不做** 不进入承诺路线。

## 2. DuskMVX 当前模块与公开面规模

| 模块或目录 | 真实职责与依赖 | 证据 |
|---|---|---|
| `:dawn` | Android 框架本体，单一公开坐标承载初始化、架构、网络、数据库、工具和视图；公开签名暴露 AndroidX、Room、协程、Gson、OkHttp、Retrofit、RxJava | `MVX/settings.gradle.kts:3–8`；`MVX/dawn/build.gradle.kts:93–132` |
| `:auto-service-ksp` | JVM 编译期处理器；聚合 `@AutoService` 实现，生成服务描述文件；依赖 KSP 与注解，不是运行时跨平台插件系统 | `MVX/auto-service-ksp/build.gradle.kts:1–22`；`MVX/auto-service-ksp/src/main/java/com/dusk/auto_service_ksp/AutoServiceProcessor.kt:27–88` |
| 根工程的 `examples/modules/app`、`login`、`main-compose` | 示例宿主与业务模块，演示 Android 接入，不是三个公共框架坐标 | `MVX/settings.gradle.kts:6–8` |
| `examples/quick-start` | 独立消费者工程，可指定隔离候选仓库；适合借鉴接入验收方法 | `MVX/examples/quick-start/settings.gradle.kts:1–16` |
| `examples/gradual-integration` | 独立渐进接入与能力目录工程 | `MVX/examples/gradual-integration/settings.gradle.kts:1–16` |
| `examples/plugin-initialization` | 独立插件初始化消费者，候选仓库与公开仓库明确分离 | `MVX/examples/plugin-initialization/settings.gradle.kts:1–22` |

按 `git ls-files` 限定文件、只计 `dawn/src/main` 中 Kotlin/Java，框架为 **143 个文件、28,431 个物理行**；其中 `util/**` 为 **73 个文件、23,025 行**。这些数字含注释、空行和内部类型，不代表需要移植的业务量。网络 14 文件／775 行，基础架构 13／701，MVI 9／518，MVVM 7／377，SSE 3／269，WebSocket 4／387。计数方法见研究证据第 3.1、7.2 节。

接口快照 `MVX/dawn/api/dawn.api:1–3066` 有 **218 个公开类型块、2,380 个缩进公开成员条目**；包含生成的构造器、属性访问器、数据类及绑定类型，不能当成 2,380 个手写功能。`util` 占 92 类型／1,548 成员条目；网络 17／59，Room 7／106，SSE 10／59，WebSocket 8／75；`auto-service-ksp/api/auto-service-ksp.api:1–13` 为 2 个公开类型。保留接口快照的方法，**不把整个 Android 接口面变成 KMP 兼容包袱**。

仓内 `MVX/CLAUDE.md` 仍有旧版本、无测试、旧 Toast 初始化等描述，与当前源码不一致。本研究以当前文件为准：最小插件入口已存在，且不只是早期 `DawnBridge` 门面。

### 2.1 公开坐标、接口快照与发布渠道不能混记

当前公开渠道的仓内记录是 `com.github.asasa868:DuskMVX:1.1.0`（JitPack）；处理器通过同坐标 `ksp` classifier 引入，没有独立 `auto-service-ksp` 用户坐标，也不应让消费者声明 `com.github.asasa868.DuskMVX:dawn`。证据为 `MVX/README.md:35–65,94`。`jitpack.yml:13` 中的 group/artifact 是构建发布配置，不能脱离 JitPack 单产物规则当作用户接入坐标。

`io.github.asasa868:Dusk:1.1.0` 是当前配置的 Maven Central／本地候选坐标；仓内 README 明确 Central 尚未核验，见 `MVX/README.md:35,65,92` 与 `MVX/gradle.properties:27–31`。本轮没有下载公开 AAR、验证其摘要或重新执行消费者，不把仓内“JitPack 已发布”记录扩写成全部渠道本轮已核实。API dump 和比较任务分别是 `MVX/dawn/api/dawn.api:1–3066`、`MVX/dawn/build.gradle.kts:378–405`。DuskKMP 只借鉴这些检查思路，不继承坐标、凭据或发布脚本。

## 3. 能力矩阵

矩阵中 `base/`、`network/`、`util/`、`room/`、`mvi/`、`mvvm/`、`sseClient/`、`webSocket/`、`tools/`、`view/` 以及根级 Kotlin 文件，均相对 `MVX/dawn/src/main/java/com/lzq/dawn/`；`dawn/`、`auto-service-ksp/`、`gradle.properties`、`jitpack.yml` 相对 MVX 仓库根。后续仅写文件名时沿用同单元格前一个文件的目录。行号定位公开入口或核心实现。

| 编号／能力 | 公开入口与源码证据 | 可移植性与 KMP 路线 | 快速开发价值 | 优先级／进入版本 |
|---|---|---|---|---|
| C01 初始化门面 | `dawn/src/main/java/com/lzq/dawn/DuskMVX.kt:9–24`，`initialize`、`snapshot` | C：改为显式创建可关闭的框架实例；不传通用 Android Application | 统一接入与诊断入口 | P0／0.1.0 |
| C02 有限插件配置 | `DawnConfiguration.kt:10–51`；`DawnPlugins.kt:9–32`，仅 Core、Logging | A+C：保留先收集、校验、冻结再安装；跨模块用类型化安装项，暂不开第三方插件协议 | 按需启用，避免全家桶 | P0／0.1.0 |
| C03 初始化幂等、冲突、失败补偿 | `DawnConfiguration.kt:56–82`；`DawnInitializationRuntime.kt:23–49` | C：实例级配置；失败逆序关闭已创建资源，补偿失败可观察 | 避免半初始化、重复注册和资源泄漏 | P0／0.1.0 |
| C04 Application 生命周期及模块发现 | `base/app/RootApplication.kt:34–74`；`base/app/ModuleApplicationProxy.kt:29–72` | B+C：Android 宿主适配；公共层显式组合，不照搬 ServiceLoader | 多业务模块组合有价值，自动发现收益不足 | P1；自动发现 P3 |
| C05 HTTP、请求头、拦截器、超时 | `network/DawnNetWork.kt:25–116`；接口快照 `dawn/api/dawn.api:706–718` | C：Ktor Client；Android/桌面选引擎，iOS Darwin，Wasm 浏览器选已核实变体；禁止 common API 暴露 Retrofit/OkHttp | 框架首要提效点 | P0／0.1.0 |
| C06 响应信封与错误处理 | `network/core/IResponseEnvelopeParser.kt:13`；`network/core/IResponseCode.kt:13`；`dawn/api/dawn.api:794–818` | A+C：显式序列化和应用级信封映射，HTTP、传输、解码、业务失败分层 | 快速对接不同后端 | P0／0.1.0 |
| C07 SSE | `sseClient/SseClient.kt:29–51,87–143`；`Sse.kt:1` | C：基于 Ktor SSE 的冷流；重新验收取消、事件边界、重连、Last-Event-ID；不迁移 JVM InputStream/AtomicReference 实现 | 流式生成、进度、推送 | P1／0.3.0 |
| C08 WebSocket | `webSocket/WebSocketClient.kt:33–50,107–142`；`WebSocketStrategy.kt:14–38` | C：Ktor WebSockets，会话显式启动与关闭；浏览器握手头和 ping 能力单独表达 | 实时双向通信 | P1／0.4.0 |
| C09 MVI 意图与状态 | `mvi/view/v/BaseMviViewModel.kt:30–83`；`mvi/view/i/BaseMviIntent.kt:12` | C：不可变状态＋明确事件语义；不复刻可变 intent 挂状态载荷 | 统一异步页面流程 | P0／0.1.0，使用 KMP 资产 |
| C10 MVI 活跃观察者消费确认 | `mvi/view/v/AcknowledgedIntentFlow.kt:23–26,63–78` | A+C：有意义的是交付语义；CopyOnWriteArrayList 与内部协程接口不直接迁移 | 防止丢事件，但不能承诺后台可靠队列 | P0 先定义边界；高级确认 P3 |
| C11 MVVM、LiveData、RxJava | `mvvm/vm/BaseMvvmViewModel.kt:29–38,89–140` | C：协程＋StateFlow 接入现有架构；不给 commonMain 引入 LiveData/RxJava | 迁移现有团队的成本低 | P1 文档示例；无独立 MVVM 基类版本 |
| C12 Activity/Fragment/ViewBinding 基类 | `base/view/BaseRootActivity.kt:21`；`BaseRootFragment.kt:23`；`mvi/view/v/BaseMviActivity.kt:29`；`mvvm/v/BaseMvvmActivity.kt:1` | D：Android View 不跨平台搬运；Android 原生消费者直接使用状态与网络 | 只对旧 Android 项目有价值 | 不做跨端基类；可选接入示例 |
| C13 Room 数据库、DAO、迁移 | `room/DawnRoom.kt:20–53,118`；`BaseDao.kt:18`；`DawnDatabaseManager.kt:27` | C：Room KMP 或 SQLDelight 按目标选择；JVM Class、反射建库和 Android openHelper 不进公共接口 | 离线数据与迁移 | P1／0.6.0（owner 已确认四端需求，优先验证 SQLDelight） |
| C14 文件读写、复制、进度 | `util/file/FileIOUtils.kt:32`（875 行）；`FileUtils.kt:31`（1,523 行）；`OnProgressUpdateListener.kt:9`；`OnReplaceListener.kt:11` | A+B+C：Okio 字节与沙箱文件适配；浏览器采用文件句柄/选择器，不能伪造任意路径 | 下载、缓存、导入导出 | P1／0.5.0 |
| C15 路径、外置存储、FileProvider | `util/file/PathUtils.kt:14`；`SDCardUtils.kt:17`；`SDCardInfo.kt:12`；`util/init/DawnFileProvider.kt:13` | B：应用目录、用户选中文件区分；外置 SD 卡与 content URI 仅平台扩展 | 降低平台路径接入成本 | P1 沙箱；外置盘 P3 |
| C16 日志与开关、格式化、异常信息 | `util/log/LogUtils.kt:30`（938 行）；`LogFormatter.kt:25`；`LogClass.kt:9`；`dawn/src/main/java/com/lzq/dawn/DawnPlugins.kt:27–32`；`util/throwable/ThrowableUtils.kt:13` | A+C：统一 facade；控制台、Android 日志、文件输出分开；异常格式化只保留有价值部分，文件日志按需依赖文件模块；TagHead.java 与 DawnLogSwitchRegistry.kt 是格式化与开关支撑，不另造跨端工具入口 | 联调与上线诊断 | P0 控制台；P2 文件输出 |
| C17 崩溃采集 | `util/app/CrashUtils.kt:15`；`CrashInfo.kt:11`；`OnCrashListener.kt:9` | B+C：平台异常钩子、native crash、浏览器异常并不等价；先提供可接外部系统的日志入口 | 诊断有价值，承诺全端崩溃 SDK 风险高 | P3；不内建监控平台 |
| C18 应用版本、安装、清理、重启 | `util/app/AppUtils.kt:27`；`AndroidVersion.kt:12`；`CleanUtils.kt:15`；`AppInfo.kt:11` | B：版本号由宿主注入；安装 APK、枚举应用、重启与清理不是跨端能力 | 版本诊断高，安装管理低 | P1 版本；其余不做 |
| C19 Activity 栈与应用前后台 | `util/components/acivity/ActivityUtils.kt:28`；`ActivityLifecycleImpl.kt:21`；`ActivityLifecycleCallbacks.kt:15`；`OnAppStatusChangedListener.kt:11` | B+C：生命周期适配；不让公共层获取 topActivity | 生命周期与资源释放价值高 | P1／0.2.0 |
| C20 Intent、Service、URI | `util/components/intent/IntentUtils.kt:24`；`service/ServiceUtils.kt:15`；`uri/UriUtils.kt:27` | B+C：打开链接、文件选择等按能力拆；Service/Intent 不建立 common 仿真层 | 常用外部交互 | P2／0.5.0 仅明确场景 |
| C21 设备、系统、ROM、电话 | `util/device/DeviceUtils.kt:33`；`RomUtils.kt:21`；`RomInfo.kt:9`；`PhoneUtils.kt:23` | B+C：只保留系统族、应用版本、语言等非唯一信息；IMEI/硬件 ID/ROM 私有接口不迁移 | 诊断和适配的最小信息 | P1／0.5.0；敏感标识不做 |
| C22 亮度、音量、震动、语言 | `util/device/BrightnessUtils.kt:15`；`VolumeUtils.kt:14`；`VibrateUtils.kt:18`；`LanguageUtils.kt:16` | B：能力探测；应用语言策略由宿主掌握，不能静默改全系统设置 | 少数业务有用 | P2 语言/触觉；亮度音量 P3 |
| C23 剪贴板 | `util/clipboard/ClipboardUtils.kt:15` | B：Android/iOS/桌面/浏览器分别适配；浏览器安全上下文和用户手势限制必须暴露 | 高频工具 | P2／0.5.0 |
| C24 单位、字符串、正则、转换 | `util/convert/ConvertUtils.kt:35`；`string/StringUtils.kt:15`；`regex/RegexUtils.kt:12`；`RegexConstants.kt:9`；`size/SizeUtils.kt:15` | A+B：只挑补足标准库的业务无关小能力；px/dp/sp 使用 Compose 或平台密度；正则跨引擎测试 | 少量工具可减少样板 | P0 只用标准库；新增工具需实际复用证据 |
| C25 编码、加密 | `util/encode/EncodeUtils.kt:15`；`encrypt/EncryptUtils.kt:32`（1,151 行） | A+C：Base64/字节编码使用标准库；摘要和密钥由受维护实现与平台安全存储承担；不移植 java.security 全套工具 | 编码有用；密码学误用成本高 | P1 编码；加密工具大全不做 |
| C26 JSON/Gson | `util/gson/GsonUtils.kt:17` | C：kotlinx.serialization；不保留反射、TypeToken 或 Gson 配置形状 | 网络和持久化共用模型 | P0／0.1.0 |
| C27 线程池、任务、调度 | `util/execution/thread/ThreadUtils.kt:22`；`Task.kt:16`；`SimpleTask.kt:11`；`ThreadPoolExecutor4Util.kt:17`；`LinkedBlockingQueue4Util.kt:11`；`UtilsThreadFactory.kt:14` | A+C：结构化协程、可注入调度器；不模拟 Web 线程池，不添加 GlobalScope | 页面取消、并发和测试确定性 | P0／0.1.0 |
| C28 进程、Shell、反射 | `util/execution/process/ProcessUtils.kt:29`；`execution/shell/ShellUtils.kt:17`；`CommandResult.kt:9`；`util/reflect/ReflectUtils.kt:20`；`ReflectException.kt:9` | D：不是全端公共契约，存在平台权限和安全差异 | 框架主路径收益低 | 不做；宿主自行隔离 |
| C29 网络状态、Wi-Fi、局域网权限 | `util/network/NetworkUtils.kt:41`；`NetworkChangedReceiver.kt:24`；`NetworkType.kt:9`；`WifiScanResults.kt:16`；`OnNetworkStatusChangedListener.kt:9`；`LocalNetworkPermission.kt:14–31` | B+C：网络可达性只能作提示；业务仍处理请求错误。Wi-Fi 扫描、局域网权限单独按平台暴露 | 离线提示有用，Wi-Fi 管理非通用 | P2；不把 connected 当请求成功保证 |
| C30 权限检查 | `util/network/LocalNetworkPermission.kt:18–31`；`util/notification/NotificationUtils.kt:107` | B+C：当前只找到具体功能内检查，**未找到通用 PermissionUtils**；新框架只抽象已实现的权限能力与不支持状态 | 授权拒绝与降级路径 | P2／0.5.0 |
| C31 通知、通知渠道 | `util/notification/NotificationUtils.kt:22`；`ChannelConfig.kt:17` | B+C：平台通知与应用内消息分开；不承诺全平台相同渠道、后台投递和推送 | 提醒有价值，范围大 | P3；不进入 1.0 必备 |
| C32 Toast | `util/toast/ToastUtils.kt:15–54` | B+C：应用内消息交给可选 Compose Snackbar/宿主 presenter；Android Toast 为独立适配，不默认全局弹出 | 统一错误体验 | P1／0.2.0 应用内反馈 |
| C33 时间 | `util/time/TimeUtils.kt:20`（1,769 行）；`TimeConstants.kt:11` | A+C：优先 Kotlin 时间与可注入 Clock；时区/日历按需 kotlinx-datetime；耗时使用单调时钟 | 日志、过期、测试 | P0 时钟；复杂格式 P3 |
| C34 图片、资源、元数据、压缩 | `util/image/ImageUtils.kt:58`；`ImageType.kt:9`；`util/resource/ResourceUtils.kt:18`；`metaData/MetaDataUtils.kt:18`；`util/zip/ZipUtils.kt:24` | B+C：不搬 Bitmap/Resources/ZipFile 大全；共享资源走 Compose，图片与归档按实际场景另选库 | 少量场景有用，大而杂部分价值低 | P3 |
| C35 UI、沉浸式、加载视图 | `util/view/SystemBarInsets.kt:9`；`view/DawnLoadingView.kt:24`；`LoadingView.kt:7`；`ShapeLoadingView.kt:19`；`ShapeLoadingDialog.kt:15` | B+C：Compose 各端原生布局，状态驱动加载/错误槽位；不移植 Android View 动画 | 快速构建一致页面 | P1 示例模式；不承诺设计系统 |
| C36 EventBus、生命周期扩展 | `tools/EventBusUtils.kt:12`；`tools/extensions/ActivityExt.kt:22–49` | C：明确的 StateFlow/Flow 和 LifecycleOwner；不引入跨端全局事件总线 | 减少隐式依赖 | P1／0.2.0，EventBus 不做 |
| C37 键值存储 | `dawn/src/main` 全量检索无 SharedPreferences/MMKV/DataStore 入口；现有存储主要是 Room 与文件 | C：这是新框架补充能力，不冒充 DuskMVX 已有 API；优先 DataStore 1.3.0 core 系列，Settings 为备选 | 会话、开关、小配置 | P1／0.2.0 |
| C38 KSP 服务注册 | `auto-service-ksp/src/main/java/com/dusk/auto_service_ksp/AutoServiceProcessor.kt:35–88` | D：当前产物为 JVM META-INF/services；Native/Wasm 不自动消费。首期显式配置；未来 KSP 生成 Kotlin 注册函数另立项 | 小项目收益不足以抵消构建复杂度 | P3；不复制处理器 |
| C39 API 快照与候选消费者 | `dawn/build.gradle.kts:378–405`；`dawn/api/dawn.api:1`；`examples/quick-start/settings.gradle.kts:5–10` | A+C：保留可执行接口差异和仓外消费者门禁；实现应是 KMP 多目标验证 | 防止不可接入的“发布成功” | P0 规划／候选版前落地 |
| C40 发布与 JitPack | `gradle.properties:27–31`；`dawn/build.gradle.kts:150–162`；`jitpack.yml:12–13` | C：DuskKMP 使用独立模块坐标与 KMP 变体；不复制 AAR＋KSP classifier 的单坐标策略 | 消费者可靠解析 | P0 设计；实际公共发布另行授权 |
| C41 域名容灾（DuskMVX 2.4） | DuskMVX `docs/dusk-2.4-runtime-capabilities.zh-CN.md` §4 | A+C：现有 Ktor HTTP 与结构化错误已覆盖传输基础，但无备用域名策略；KMP 采用独立 `NetworkWithFailover` 显式列出 HTTPS 来源，仅对可识别超时重放冻结的 GET/HEAD 请求；不支持自动域名发现、软质量切换、跨配置版本重放或任意客户端 | 显式容灾对网络边界有价值，不能隐式转发凭据或降低 TLS | P1 候选；行为门槛与宿主安全授权通过后再定版本 |
| C42 键值存储与宿主加密装饰（DuskMVX 2.4 对齐） | `modules/dusk-core/src/commonMain/kotlin/io/github/asasa868/dusk/core/KeyValueStore.kt:7–99`：`KeyValueStore`、`MemoryKeyValueStore`、`KeyValueCipher`、`EncryptedKeyValueStore` | B+C：core 先提供字符串键值契约与实例隔离内存实现；持久化后端（DataStore、SQLDelight 等）另立模块并重跑同一契约，不能在当前六模块暗加持久化依赖；加密装饰只收发密文并绑定存储键作为关联数据，算法、密钥、字节编码与密文版本由宿主实现，平台密钥本轮不交付 | 会话、开关与小配置；加密边界显式可控 | P1 候选；持久化与平台密钥通过独立验收后再定版本 |
| C43 显式遥测与白名单诊断（DuskMVX 2.4 对齐） | `modules/dusk-logging/src/commonMain/kotlin/io/github/asasa868/dusk/logging/Telemetry.kt:14–112`；`modules/dusk-logging/src/commonMain/kotlin/io/github/asasa868/dusk/logging/DebugDiagnostics.kt:5–30` | B：默认无同意、无自动采集与回放；只发送宿主显式提交的业务事件，输出端异常向调用方传播；诊断仅保存白名单 `DuskDiagnostic` 且有界，默认禁用，无请求正文、URL 或头部捕获；崩溃 SDK、持久队列与 Android 性能钩子不做 | 隐私门控与联调诊断 | P1 候选；自动采集与平台崩溃集成不进入 |

矩阵没有把 Android 专属实现在新平台“打勾”。P2/P3 能力按平台列出支持面；缺失必须是显式 `Unsupported` 或未发布该变体，禁止空实现假通过。

## 4. 多平台可行性与推荐取舍

### 4.1 网络、序列化与流式通信

| 能力 | 截至研究日的证据 | 建议与限制 |
|---|---|---|
| Ktor HTTP | 3.6.2 的 core/engine `.module` 已核实；2026-12-04 alpha02 已实跑 Android host OkHttp、Desktop JVM CIO 与真实 Chrome Js 请求 | 当前默认 Android=OkHttp、Desktop JVM=CIO、Wasm 浏览器=Js；iOS Darwin 暂停待验。CIO 的 Wasm 变体存在，但真实浏览器因 `node:net` 不可用失败，替换决策见 alpha02 浏览器引擎评审 |
| CIO 与浏览器引擎 | S01 当前明确 CIO 支持 JVM/Android/Native/JS/WasmJs 且当前仅 HTTP/1.x；`ktor-client-js` 也有 WasmJs 变体，但文档主要称 JS 引擎 | 不沿用“CIO 只支持 JVM/Native”的旧判断；也不只凭变体就承诺所有引擎功能。浏览器受 CORS、Cookie、混合内容、证书和禁用请求头约束 |
| SSE | S02 明确 SSE 插件在 client-core，无需另造不存在的 SSE artifact；可配置重连次数/间隔 | 实测客户端断网、EOF、取消、UTF-8 分块、多行 data、事件 id、服务器 retry 字段；业务去重由业务处理，不承诺 exactly-once |
| WebSocket | S03 官方客户端插件及 V01 WebSockets 变体支持本项目目标 | 需要选择支持 WebSocket 的引擎；OkHttp ping 配置与通用插件不同；浏览器不能随意加握手头或原生 ping 帧 |
| Retrofit / OkHttp | Retrofit 3.0.0、OkHttp 5.5.1；OkHttp 根 `.module` 只有 common、androidJvm、jvm，无 iOS/Wasm；S04、V02 | 仅 Android/JVM 引擎实现或消费者自用；KMP 根 metadata 不代表真正支持所有目标 |
| JSON | kotlinx.serialization-json 1.13.0 的 Native/JS/Wasm 变体已核实；S05、V03 | 默认 JSON；编译插件与 Kotlin 插件同版，运行库单独锁定。所有 DTO 使用显式序列化，未知字段/空值策略写进契约 |

### 4.2 存储比较：必须核到正确坐标

| 方案／稳定版本 | Android／iOS／Desktop JVM | Web/Wasm 证据 | 推荐 |
|---|---|---|---|
| Room 2.8.5 | KMP 官方设置文档和运行库变体可支撑这三类目标，平台数据库构建器仍需分别配置 | `room-runtime:2.8.5` `.module` 未见 JS/Wasm；不能作为四端统一 SQLite 后端 | 可选 Native/JVM 数据库适配；不强制传递到 Web |
| SQLDelight 2.4.1 | runtime 与 Android/Native/JVM 驱动路线；类型化 SQL，schema/迁移可审计 | runtime 与 `web-worker-driver:2.4.1` 均有 WasmJs；Web Worker/SQLite 运行环境与持久化仍须实际验证 | 若出现四端关系型需求，优先做独立可行性验证，再决定进入 0.6.0 |
| DataStore 1.3.0 | 官方 KMP 适配；Android/JVM 文件存储与 iOS Okio 存储路径有差异 | **`datastore-core`、`datastore-preferences-core` 有 JS/WasmJs**，官方文档提供 WebLocalStorage/WebSessionStorage；但 `datastore-preferences` 外层坐标未见该变体 | 优先做默认轻量持久化模块，使用已核实 core 坐标。不能拿 Android 外层坐标误判“不支持 Web” |
| multiplatform-settings 1.3.0 | SharedPreferencesSettings、NSUserDefaultsSettings、PreferencesSettings 等 | 发布变体与固定标签文档确认 `StorageSettings` 对 JS/WasmJS 使用 Web Storage | 作为备选；若只需同步小键值可比 DataStore 更轻。不同时内置两套默认后端 |

证据：S06–S09、V04–V07。浏览器 Web Storage、配额、用户清除、无痕模式及多标签并发，与本地事务文件或 SQLite 不同；任何方案都不能承诺跨端同等持久性、加密、进程同步或后台执行。DataStore 1.3.0 的新 Web 能力仅完成官方文档与制品层核实，尚无本仓运行验证；若后续验收失败，应重新评审后端并重跑相同契约，不能退成静默内存存储。

### 4.3 其他平台边界

| 能力 | 实现路线与已核实证据 | 明确不承诺 |
|---|---|---|
| 文件／字节 | Okio 3.18.2 有项目目标变体，字节缓冲可共享；应用目录、文件选择和内容 URI 使用小型平台工厂，见 V08、S10 | `.module` 有 Wasm 不代表浏览器可以使用任意系统路径；本轮未核实完整浏览器文件 API |
| 日志 | common facade＋级别、标签、脱敏；Android、JVM、iOS、Web 控制台分别输出；文件输出放可选模块 | 浏览器无任意磁盘日志目录；不把 println 当全平台可靠采集；无默认上传 |
| 生命周期 | `org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0` 有目标变体，S11 明确平台事件映射和 Desktop Main dispatcher 配置 | 浏览器页面关闭不能依赖 DESTROYED 完成可靠保存；窗口关闭与移动端后台不同 |
| UI | Compose Multiplatform 1.13.0 的官方兼容表覆盖 Android、iOS、Desktop 和现代浏览器；S12、S13 | 框架不接管宿主全部 UI，不强推 Android View，不提供 JS 降级或 SEO/DOM 方案。查询的官方稳定级别页将 Kotlin/Wasm 与对应 Compose Web 都标 Beta，依赖有稳定版本号不等于平台支持等级相同 |
| 权限 | Android 按具体运行时/特殊权限，iOS 按资源授权，Web 按安全上下文、手势和 Permissions API；见 S14–S16 | “Desktop/Web 没有运行时权限”不准确：Web 受授权和浏览器政策约束，macOS 等桌面也有隐私授权；只能说没有一套通用的 Android 危险权限模型 |
| 协程／线程 | 公共代码结构化并发；默认/IO/Main 由平台与宿主提供，测试注入调度器；稳定 coroutines 1.11.0，当前仓 1.10.2 | 不把 Dispatchers.IO 当所有目标都相同的线程池，不封装万能 ThreadUtils |
| 时间 | Kotlin 2.5.0 的 `kotlin.time.Clock`、Instant、Duration；复杂日历选 kotlinx-datetime 0.8.0，见 S17、V12 | 墙钟不用于耗时；不自造全球格式化、节假日和农历大全 |
| 设备／系统 | common 只定义非敏感诊断字段，平台实际可用字段逐项返回，宿主版本信息注入 | 不生成“稳定跨端设备唯一标识”；浏览器信息可能缺失或被降低精度 |
| Toast／通知 | 应用内消息采用宿主回调或 Compose Snackbar；原生通知为未来平台适配模块 | 不用一个 showToast 函数假装等价于 iOS、Web、桌面系统通知，不承诺推送服务 |

## 5. 对 DuskKMP 现有资产的结论

| 资产 | 处置建议 | 依据与必须补上的验证 |
|---|---|---|
| `modules/dusk-core/Store.kt` | **改造后移入 `dusk-state`**，保留 StateFlow 与纯 Reducer 价值 | `KMP/modules/dusk-core/src/commonMain/kotlin/io/github/asasa868/dusk/core/Store.kt:16–65`；锁内发送 effect、重入 dispatch、慢订阅者、父取消与 close 交错有待补验；现有测试未覆盖这些边界，不能宣称已复现缺陷 |
| `modules/dusk-core/AsyncTask.kt` | **保留需求，改造实现边界**，归状态模块而非框架定义 | `AsyncTask.kt:18–45,48–105`；已有最新请求、取消、错误映射语义。补取消但底层不合作返回、启动/取消并发、资源关闭与失败映射保真测试 |
| 当前 `dusk-core` 模块名 | **重新承担框架核心**；不让状态工具继续定义框架定位 | 当前仅两个生产文件、依赖协程：`KMP/modules/dusk-core/build.gradle.kts:34–40`；尚未公共发布，迁移成本低 |
| `dusk-compose` | **改造或移除冗余别名**，最终承担生命周期与消息宿主接入 | `KMP/modules/dusk-compose/src/commonMain/kotlin/io/github/asasa868/dusk/compose/StateFlowCompose.kt:8–10` 只转调 collectAsState，无自有测试；不能称生命周期感知适配已完成 |
| 共用示例与三个活跃宿主 | **保留骨架，重做主场景** | `KMP/apps/composeApp/src/commonMain/kotlin/io/github/asasa868/dusk/samples/compose/DemoPresenter.kt:59–81` 目前用 delay 和常量资料，不是真网络；保留取消、失败、重试操作作为验收入口 |
| iOS 示例／framework 配置 | **保留暂停，不补最终验收** | `KMP/apps/composeApp/build.gradle.kts:24–28`；历史 CI 仅证明当时模拟器测试、链接与构建，不能宣称当前交互验收完成 |
| `dev` | **保留命令入口，未来加隔离与诊断** | `KMP/dev:39–80`：三端启动可复用；Android 分支实际本机构建、iOS 可启动模拟器，未来实施应遵循工作区构建规则；本次未执行 |
| 测试与 CI | **保留基础任务，再按新能力扩展行为门禁** | 11 个核心 common 测试、1 个 Android host 用例、3 个示例 reducer 用例；`.github/workflows/ci.yml:11–63`。空测试任务不算适配器或桌面行为测试通过 |

最终范围、依赖关系和迁移顺序见 [架构](architecture.zh-CN.md)，每个版本的进入条件、失败场景和门槛见 [路线图](roadmap.zh-CN.md)。
