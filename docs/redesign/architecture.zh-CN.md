# DuskKMP 快速开发框架架构提案

> 研究日期：2026-12-04；阶段：E1；契约草案 D1，待项目级确认后才作为实现基线。本文是同一项目的唯一跨端设计契约入口，后续任务引用章节与编号，不为四个平台各做一份冲突契约。本文只设计，不包含已实现的新 API；iOS 最终验收继续暂停。

## 1. 产品定位与成功标准

**定位：以最少接入步骤提供网络、页面状态、日志和高频平台能力的 Kotlin 多平台快速开发框架，支持可选 Compose 界面接入。** 状态管理只是其中一个模块；复用 DuskMVX 的接入体验和能力组织方式，不追求 Android API 数量对等。

典型使用者从空 KMP 工程出发，在 Android、Desktop JVM 或浏览器上，用同一份 DTO、仓库与页面状态跑通“点击加载 → HTTP → 状态展示 → 失败/取消 → 日志可查”；平台引擎与宿主入口保持很薄。最终目标含 iOS，但在 owner 明确恢复并完成对应验收前，所有新能力的 iOS 状态均标“设计目标／待验证”。

验收中的“五分钟”指：官方基础工具链、项目模板、依赖缓存与可访问仓库已准备好，从文档第一个接入步骤开始，到一个目标端完成成功与失败交互。首次 SDK 安装、下载依赖、签名、模拟器安装不计时，另记准备成本。至少由一位未参与实现者执行并记录步骤、耗时与阻塞。不能用维护者已有工程启动很快来证明。

### 1.1 当前事实与新设计的分界

- 当前 README 仍定位状态与异步任务库，`README.md:3,18,48` 明确无内置网络；这是待实施迁移的历史事实，不是新产品定义。
- 当前 Gradle 包含五个模块，公开库是 `dusk-core` 与 `dusk-compose`，另有共享示例和 Android/Desktop 宿主，见 `settings.gradle.kts:18`；公共坐标尚未可用，见 `README.md:20–27`。
- 现有两份核心生产文件与一份 Compose 别名是候选资产，不能据此把“通用框架”缩回状态库；详见能力矩阵第 5 节。

## 2. 五分钟接入路径（目标体验）

按当前 0.1.0 内部候选实测接入步骤见 [最短接入指南](../接入指南.zh-CN.md)。真实候选坐标为 io.github.asasa868:dusk-starter:0.1.0-alpha01；仅从隔离候选仓库解析，不代表已发布到公网。未参与实现者已按该指南完成三种目标、两种入口的计时验收，均在五分钟内。

| 步骤 | 新项目中的操作 | 完成后可观察结果 | 失败如何定位 |
|---|---|---|---|
| 1. 选择端与依赖 | KMP 模板保留 Android、JVM、wasmJs 中需要的目标；commonMain 加 `io.github.asasa868:dusk-starter:0.1.0-alpha01`。0.1.0 的 Compose UI 直接使用模板依赖，dusk-compose 的生命周期适配留待 0.2.0；序列化编译插件与 Kotlin 插件同版 | common DTO、状态和仓库可引用；不要求引入数据库、权限或 KSP | 坐标/变体缺失应立即解析失败；禁止回退源码 project 依赖掩盖发布问题 |
| 2. 提供宿主环境 | common 定义应用创建入口；Android 注入 Application 级上下文，Desktop 提供窗口/应用作用域，Web 提供浏览器作用域；iOS 接入步骤只写设计，暂停期间不执行 | 一个可关闭的框架实例；平台对象只存在对应 source set | 缺少必需平台能力时创建失败并返回明确阶段信息，不等到第一次请求才崩溃 |
| 3. 安装最小组件 | 显式安装 Logging、Network，Core 隐含存在；注入允许的 base URL、JSON 策略、超时和可选引擎；State 可独立创建，无须安装全局状态单例 | 初始化日志只报告已安装项；未安装模块无磁盘、网络和权限副作用 | 重复安装、缺依赖、无效配置在资源创建前拒绝 |
| 4. 接入一个场景 | 示例 DTO 为 `Profile(id, displayName)`；仓库请求 `/v1/profiles/demo`；页面状态为初始/加载/成功/失败/取消；日志记录请求编号、耗时、结果类别 | 点击加载后显示返回值；测试服务可切换错误或延迟 | 显示稳定错误代码，调试日志可关联请求；不显示令牌或原始响应正文 |
| 5. 使用基础工具并运行 | 使用注入 Clock 显示更新时间、单调时钟记录耗时，标准库编码小工具；运行一个宿主，测试成功、错误、取消，退出关闭实例 | 网络＋状态＋日志＋常用工具一条闭环 | 关闭后无请求/订阅/线程残留；取消不是失败 Toast |

接入不要求继承 BaseApplication/BaseActivity、不修改全局事件总线、不接入 KSP 或 DI 框架、不把项目内示例当公共库。Android INTERNET 声明、Web 同源/CORS 与实际请求地址需在最短接入说明中出现；示例使用自有可控测试服务或本地测试夹具，不能把第三方公网稳定性当框架验收条件。HTTP 本地夹具需要显式的开发网络策略与设备可达地址，不放开生产 cleartext 策略；生产默认 HTTPS。

### 2.1 统一示例接口与模型契约

这是验收夹具协议，不是生产后端建设任务。当前没有创建服务、修改应用代码或启动端口。

| 契约编号 | 方法／路径 | 入参与头 | 输出 | 可失败场景 |
|---|---|---|---|---|
| HTTP-01 | GET `/v1/profiles/demo` | 可选 `scenario=success/failure/slow/malformed`；请求关联编号；不得写死令牌 | 200 JSON：`id` 为字符串，`displayName` 为非空字符串；不要求 code/msg/data 信封 | 404/500；延迟超过超时；非法 JSON；缺必填字段；浏览器预检拒绝 |
| SSE-01 | GET `/v1/events` | Accept 为 text/event-stream；恢复时可提供 Last-Event-ID | 带 id 的多事件、UTF-8 与多行 data；可注入中断 | 错媒体类型、分块中断、未闭合事件、重连耗尽、用户取消 |
| WS-01 | `/v1/socket` 升级 | 浏览器只使用允许的鉴权方式；子协议显式指定 | 文本回声、二进制回声和正常 close | 握手拒绝、断线、队列达到上限、关闭时仍有发送 |

| 数据模型 | 字段与语义 |
|---|---|
| `Profile` | 字符串 `id`、`displayName`；页面数据不携带平台对象 |
| `LoadState<Value>` | 初始、加载、成功数据、稳定失败、取消；新旧请求覆盖规则由状态模块定义 |
| `DuskFailure` | 稳定类别、稳定代码、可展示消息、可选关联编号；类别至少区分传输、超时、HTTP、解码、业务、平台不支持。原始异常仅内部诊断保留 |
| `AppMetadata` | 宿主注入应用版本与构建标识；可选系统族、语言；缺失是合法情况，不含唯一设备标识 |
| `CapabilityStatus` | 支持、受限、不支持、需宿主配置；权限的授权状态单独定义，不能把“不支持”映射成“已授权” |

业务信封由调用方适配：无信封 DTO、顶层 code/msg/data、嵌套字段都应能接入，但框架不能猜成功码或自动剥离某个 JSON 字段。取消异常保持协程取消语义，不转换为普通失败。

## 3. 模块与依赖规则

### 3.1 最小模块及后续可选模块

统一建议 group 为当前已使用的 `io.github.asasa868`，artifact 以 `dusk-` 区分；发布权限和命名冲突在实际发布前确认。本提案不借用 DuskMVX 的 `Dusk` 坐标、不改变命名空间授权。表中的模块不存在者均为拟建。

| 模块 | 职责／公开面 | 允许依赖 | 进入阶段 |
|---|---|---|---|
| `dusk-core` | 框架实例、类型化组件键、配置校验、资源所有权、错误分类、Clock/调度器等最小宿主契约 | Kotlin 标准库、协程；不依赖 UI、网络、数据库、日志实现 | 0.1.0-alpha01 |
| `dusk-state` | 纯 Reducer、StateStore、异步任务状态、取消与一次性事件；不强制基类或全局容器 | core、协程 | 0.1.0-alpha01，从旧 core 迁入 |
| `dusk-logging` | 级别、标签、脱敏、结构化诊断与平台控制台 sink | core；不依赖文件模块 | 0.1.0-alpha01 |
| `dusk-network` | Ktor HTTP、序列化、错误/信封适配、引擎工厂；公共高级扩展保留 Ktor 原生配置逃生口 | core、Ktor、serialization；平台 source set 分别依赖引擎 | 0.1.0-alpha02 |
| `dusk-starter` | 纯依赖聚合，快速接入 core/state/logging/network；无独立全局对象、无自动启动 | 对四模块使用有意的 API 导出 | 0.1.0-alpha02 |
| `dusk-compose` | 生命周期感知收集、框架实例/页面作用域接入、应用内消息宿主；不用只改名的别名堆 API | core、state、Compose runtime、已核实 KMP lifecycle；UI 反馈用到的 Compose UI 依赖需明确 | 0.2.0 完整交付；alpha01 不发布该模块 |
| `dusk-storage` | 小数据持久化、默认值、schema 升级、错误与观察；默认候选 DataStore core 系列 | core、DataStore；不依赖 Room | 0.2.0 |
| `dusk-network-sse` | SSE 会话与重连策略，复用注入 HttpClient | network、协程；底层 SSE 已在 Ktor core，无额外虚构依赖 | 0.3.0 |
| `dusk-network-websocket` | WebSocket 会话、限额发送与可观察关闭 | network、Ktor WebSockets | 0.4.0 |
| `dusk-io` | 有边界的应用目录、流式读写、用户文件句柄；字节层用 Okio | core、Okio；平台选择器在 source set | 0.5.0 |
| `dusk-platform` | 经过实际场景验收的非敏感设备信息、剪贴板/外链与少量权限能力；能力表逐平台公开 | core；依赖平台 SDK，不依赖 Compose | 0.5.0 |
| `dusk-logging-file` | 轮转、容量上限、导出、关闭时刷盘；Web 仅显式导出或标不支持 | logging、io | 0.5.0，出现文件日志场景才建 |
| `dusk-database-sqldelight` 或 `dusk-database-room` | 仅一个经场景证明有价值的薄适配：创建、迁移、关闭与消费者范例；不建立万能 DAO | core、所选数据库；Room 不发布 Wasm 变体 | 0.6.0 条件版本 |

没有 `dusk-utils` 大桶、Android 兼容总包、反射扫描模块或全局 EventBus。纯标准库已解决的字符串、编码、时间单位不再包装；只有至少两个真实调用场景共用并有明确语义增量时才添加工具函数。图片加载、导航、DI、系统通知、加密平台、崩溃监控都在候选池，不进入最小 starter。

### 3.2 依赖图

箭头表示“依赖”。虚线为条件模块，均不成为 core 的反向依赖。

```mermaid
flowchart TD
    App[业务应用] --> Starter[dusk-starter]
    App --> Compose[dusk-compose 可选]
    Starter --> State[dusk-state]
    Starter --> Network[dusk-network]
    Starter --> Logging[dusk-logging]
    Starter --> Core[dusk-core]
    Compose --> State
    Compose --> Core
    State --> Core
    Network --> Core
    Logging --> Core
    SSE[dusk-network-sse 可选] --> Network
    WS[dusk-network-websocket 可选] --> Network
    Storage[dusk-storage 可选] --> Core
    IO[dusk-io 可选] --> Core
    Platform[dusk-platform 可选] --> Core
    FileLog[dusk-logging-file 条件] -.-> Logging
    FileLog -.-> IO
    Database[单一数据库适配 条件] -.-> Core
```

### 3.3 可以自动失败的依赖约束

后续实施必须把这些规则放进可执行检查，不只写在文档中。本轮只验证设计文档存在性，不创建构建门禁脚本。

1. `dusk-core` 依赖图不得含 Compose、Ktor、Room/SQLDelight、Android View。状态与网络不得反向依赖 UI。CI 解析依赖图并断言，而非仅查文本字符串。
2. commonMain 的公开 API 不得泄漏 `Context/Activity`、`java.io.File`、`Class`、`Retrofit/OkHttpClient`、平台窗口。Ktor 类型若明确作为高级配置 API 暴露，必须用 api 依赖并纳入版本兼容测试。
3. 每个可选模块必须能从仓外单独消费；未引入的模块不能出现在消费者传递依赖与初始化副作用中。starter 是明确选择的聚合例外。
4. 平台能力用窄接口＋平台工厂，确有平台实现差异才用 `expect/actual`；普通纯逻辑不得为了形式增加 expect。所有支持声明必须有对应 actual、制品与行为证据。
5. 引擎选择只在 network 的对应 source set 或调用方注入点。默认 Android=OkHttp、Desktop JVM=CIO、iOS=Darwin（暂停待验）、wasmJs=Js。2026-12-04 真实浏览器验证发现 CIO 3.6.2 尝试加载不可用的节点网络模块，经项目级评审改为同版本 Js；替换引擎不改变页面状态契约，完整浏览器场景必须重新通过。
6. Android 构建最低版本沿用现仓 API 24 作为候选，不因上游 Compose 最低要求更低就声称整个框架支持 API 21。Desktop 默认先继承 JVM 11 字节码与开发 JDK 21 基线，是否兼容当前全部新依赖要在首次消费者任务验证。
7. 测试夹具、示例 DTO、故障注入服务与 dev 启动器均不进公共发布依赖。

2026-12-04 alpha02 的实际受测组合为 Kotlin 2.5.0、Ktor 3.6.2、serialization-json 1.13.0 与 coroutines 1.11.0。协程升级来自 Ktor 目标元数据要求，升级后 core/state/logging 完成 189 项三端回归。网络默认引擎与上述第 5 项一致；完整证据汇总共 268 次测试执行零失败、零错误、零跳过。Android 数量指 host tests，Desktop 数量指 JVM 测试；本轮未完成设备页面或桌面窗口交互，不能据此扩大运行支持承诺。

## 4. 最小插件初始化模型

### 4.1 对 DuskMVX 的参考与差异

DuskMVX 当前是有限的 Core/Logging 插件配置，先完成收集与冻结再安装，入口见 `MVX/dawn/src/main/java/com/lzq/dawn/DuskMVX.kt:9–24`、`DawnConfiguration.kt:22–51`、`DawnPlugins.kt:9–32`；初始化运行时包含回滚日志与部分不可恢复的 JVM 类加载失败处理，见 `DawnInitializationRuntime.kt:23–49`。保留这种谨慎的最小安装流程，不复制 Application 单例与进程绑定。

KMP 形态采用**显式创建、实例隔离、有限的内置组件**。一个业务应用通常一个实例，测试可同时有多个隔离实例；不需要为 Web 页面、桌面多窗口或 iOS 宿主模拟“全局 Android Application”。首次不做自动发现、模块扫描、动态下载和插件版本解析。

### 4.2 契约草案

以下名称为设计占位，不表示当前源码已有这些类型；后续实现通过项目级 API 审查确认签名。

| 入口 | 语义与约束 |
|---|---|
| `Dusk.create(environment, configure)` | 挂起创建框架实例，先收集、校验再创建资源；不提供静态可变 default；每次调用返回独立实例 |
| `DuskBuilder.install(plugin, config)` | 类型化配置；重复键、缺少依赖、依赖环、无效数值在副作用前失败；配置构建器不能被安装阶段继续修改 |
| `DuskPlugin<Config, Service>` | 核心只定义最小类型化键、依赖、配置校验和创建约定；模块提供实现。跨模块需要可见协议，但首期标实验，只承诺内置插件，不宣称第三方扩展 ABI 稳定 |
| `runtime.service(ServiceKey<Service>)` | 按类型化键获取；缺失或已关闭明确失败。外部不靠字符串强转、不反射查找服务 |
| `runtime.snapshot()` | 返回脱敏的安装项、阶段、失败类别与资源状态；读取本身不得触发模块初始化或访问平台目录 |
| `runtime.close()` | 挂起且可重复；停止新请求，逆序释放自己拥有的组件资源；借用资源不关闭；报告关闭失败，不吞异常伪装成功 |

公共协议保持极小，不增加 DI 容器、任务调度引擎或通用插件总线。若类型化协议在实现中导致不必要 API 面，应先缩成几个明确的 builder 扩展；不能用反射、internal 跨模块访问或 sealed 类型跨模块继承绕过 Kotlin 可见性。

### 4.3 生命周期与所有权不变量

1. 构建阶段只存配置；校验全部成功后按明确依赖顺序创建。组件仅在自己的安装项被使用时发生副作用；Logging 缺席与安装但关闭日志是不同配置。
2. 创建失败时，逆序关闭已成功创建且由框架拥有的资源；无法撤销的外部注册必须返回失败类别并阻止该实例继续使用。不能承诺网络、文件或系统注册天然事务化。
3. 组件键的调试名称唯一；同名不同类型亦拒绝。配置含工厂函数或平台句柄时，不用数据类 equals 猜“等价配置”；实例创建无全局重复初始化比较问题。
4. 框架创建的 HttpClient、scope 和文件 writer 由框架关闭；调用方注入的实例默认借用，除非调用方显式转移所有权。取消单次请求不关闭共享引擎。
5. `close` 后新操作稳定失败；关闭与创建/请求并发要有明确序列化语义；平台主线程资源在对应 dispatcher 释放。
6. UI 页面作用域由宿主生命周期拥有，组件不能保存 Activity/UIViewController/Window 的全局强引用。Web 不依赖 unload/DESTROYED 做可靠持久化；保存应在状态变化或可观察后台时完成。
7. 小型 `DiagnosticSink` 契约可留 core，默认关闭且无正文记录。logging 模块实现它；network 不依赖 logging 实现包，避免可选日志变成硬依赖。

## 5. 状态、错误和 UI 的组合方式

### 5.1 改造现有状态资产

`StateStore` 的 Reducer、StateFlow 和最新状态可保留；`CoroutineTask` 的取消与 generation 防旧结果覆盖思路可保留。现存 `Store.kt:46–54` 在 Mutex 内 emit effect，`close:58–63` 也取同一锁：重入消费者、慢订阅者与关闭交错必须先补确定性测试再决定局部修改还是重写内核。本轮未执行测试，不把静态风险说成已复现死锁。

拟保留的不变量：状态不可变、Reducer 纯函数、异常不提交半个 reducer 结果；页面无订阅者的一次性反馈允许丢弃并明确记录。**驱动网络等必要工作不能依赖 UI 广播 effect 恰好有人订阅**：应用服务或内部受控处理器应在页面 ready 前完成连接，或由显式调用负责；不要把必须执行的命令和临时 UI 事件放进同一无重放广播通道。

对于慢订阅者、顺序、队列上限、重入、关闭等待应先写可失败用例。若用 actor/channel，定义容量、溢出及关闭行为，不能为修锁问题制造无界队列。异步取消继续抛 CancellationException；业务失败保存稳定代码，内部仍可关联原始异常供脱敏诊断。

### 5.2 Compose 与现有 MVVM

现存 `collectAsDuskState` 只是 `collectAsState()` 别名（`dusk-compose/src/commonMain/kotlin/io/github/asasa868/dusk/compose/StateFlowCompose.kt:8–10`）。若不增加生命周期/作用域语义，优先直接使用官方 API 并迁移示例；不要仅为保留模块而冻结无价值别名。

0.2.0 才明确生命周期感知桥接与应用内消息宿主；采用官方 KMP Lifecycle 2.11.0 的平台映射，Desktop 补 Main dispatcher 的宿主依赖。MVVM 用户可在自己的 ViewModel 中组合框架服务，不要求改成 MVI；不迁移 LiveData、RxJava、BaseActivity/Fragment 的继承树。

框架不规定品牌主色、字体、间距；设计 token 归业务应用。示例沿用当前 MaterialTheme 以便比对，框架只约定 loading/error/content/empty 槽位和可访问性要求，不把它们包装成早期设计系统。

## 6. 平台能力与支持声明

| 能力 | Android | iOS | Desktop JVM | 浏览器 wasmJs |
|---|---|---|---|---|
| 网络默认设计 | Ktor OkHttp | Darwin，暂停待验 | CIO | Js；同源与跨源策略，CIO 实测失败后经评审替换 |
| 控制台日志设计 | Android 日志系统 | 平台日志适配，待验 | stderr/宿主 sink | console |
| 小数据持久化候选 | DataStore core 文件存储 | DataStore core＋Okio，待验 | DataStore core 文件存储 | DataStore core WebLocalStorage；非同等级事务语义 |
| 沙箱文件 | 应用私有目录；content URI 单独适配 | 沙箱与文件选择，待验 | 宿主选定应用目录 | 文件句柄/浏览器存储；无任意路径承诺 |
| 权限 | 逐功能运行时/特殊权限 | 逐受保护资源，待验 | 按系统隐私/沙箱，非一刀切 | 按浏览器能力、安全上下文和手势 |
| 生命周期释放 | Android lifecycle | 对应 UIViewController 事件，待验 | 显式窗口/应用关闭 | 显式实例关闭；不保证页面终止回调 |
| 应用内消息 | Compose 或宿主回调 | Compose 或宿主回调，待验 | Compose 或宿主回调 | Compose 或宿主回调 |

本表为设计，不是全端已通过矩阵。权限接口最初只支持一个真实场景，例如用户触发的剪贴板读取或通知授权，具体能力必须一致可描述；“已拒绝、受限、未决定、不支持”分别保留。不要创造 `requestAllPermissions()`。

## 7. 仓库与迁移策略

### 7.1 目录演进

保留当前扁平模块名以减少无价值搬家：`dusk-core/`、新 `dusk-state/`、`dusk-logging/`、`dusk-network/`、`dusk-starter/`；已有 `dusk-compose/`、`composeApp/`、`androidApp/`、`desktopApp/`、`samples/iosApp/` 暂不改位置。新增能力达到对应版本进入条件才创建模块。

新增消费者验收工程建议未来置于 `samples/consumer/`，作为独立 settings 工程，只解析仓外精确坐标，不允许 `includeBuild`、project substitution 或源码项目依赖。测试服务、故障夹具归测试目录，不增加生产后端模块。文档当前仅在 `docs/redesign/`，不自动创建 README/AGENTS/CLAUDE。

### 7.2 单次迁移顺序

| 顺序 | 工作包 | 可失败条件／完成证据 |
|---|---|---|
| M01 | 固定现有行为测试、接口清单与最新基准提交；审查状态效应语义 | 必需场景不明确则不能开始兼容承诺 |
| M02 | 新增 state 模块，移动并改造旧状态能力；core 留给框架核心 | 仓内消费者全部使用明确依赖；无 UI 反向依赖；关键并发/关闭测试通过 |
| M03 | 更新示例 imports 与依赖；旧包名是否保留由 API 迁移审查决定 | 没有公共制品，可一次迁移，不默认创建 deprecated 兼容外壳；不能让 core api 导出 state 又造成环 |
| M04 | 增加 logging/network/starter 的最小横向闭环 | 用真实 HTTP 夹具替换 delay 主场景；旧 delay 作为故障演示可留，不继续称为网络能力 |
| M05 | 重写定位和接入说明，扩展 dev 的诊断与消费者运行入口 | 指令适配当前工作区构建规则；本次不改启动器、不恢复 iOS |
| M06 | 后续持久化/流式/平台能力依版本进入 | 不为未立项候选提前建空模块；公开接口每次变更留差异与迁移说明 |

迁移不复制 DuskMVX 工具代码、凭据、发布脚本或本机配置。若以后明确选用源代码片段，应先审查来源与许可证义务，并单独授权；本轮没有复制实现。

## 8. 发布渠道与制品结构（仅设计）

### 8.1 坐标与版本

- 默认候选 `io.github.asasa868:dusk-core:<version>`、`dusk-state`、`dusk-logging`、`dusk-network`、`dusk-starter`、`dusk-compose`；后续同名可选模块同步版本，初期不使用每模块独立版本。
- 第一批版本使用明确预发布标记；同一版本已发布制品不可覆盖。修复用补丁号；0.x 破坏变更在 minor/pre-release 发布并提供迁移说明；1.0 后遵守公开 API 兼容承诺。
- 先用版本目录/依赖清单给出受测组合；BOM 在跨模块版本选择出现真实负担时再做，避免一个只含六行依赖的 BOM 过早成为新 API。
- 首选 Maven Central；若仍无公共发布授权，止步于隔离候选制品＋仓外消费者证据。JitPack 不作为 KMP 主渠道，不复制 DuskMVX 的 AAR 发布策略。GitHub Releases 源码归档可作为资料，不替代 Maven 变体解析。

### 8.2 目标变体清单

| 模块类别 | 应有目标 | 发布前必须核对 |
|---|---|---|
| core/state/logging/network/starter/compose/storage 等 KMP 模块 | 根 `kotlinMultiplatform` 元数据、Android、JVM、wasmJs；iOS arm64 与 simulatorArm64 作为恢复后目标 | 真实 `.module` 指向的坐标、文件、依赖 scope；Android AAR、JVM JAR、Wasm/Native KLIB 与 sources 等由当前插件实际产生，不能手写猜后缀 |
| Room 适配（若选择） | Android/JVM/iOS 可用范围 | 不发布不存在的 Wasm actual，不把根模块写成四端通用数据库 |
| 文件日志/特殊平台扩展 | 只列已实现并验收的目标 | 未支持平台返回可观察不支持或不发布该平台变体；二者在接入文档明确 |
| Swift 分发 | 未来按需要提供 framework/XCFramework 或 SwiftPM 入口 | KMP Maven iOS KLIB 不等于 Swift 可直接使用；暂停期间不创建或声称可用 |

目标 artifact 后缀受 AGP/KGP 版本与发布配置影响；应从候选仓库枚举 manifest，再由仓外消费者解析。不能把旧 `dusk-core` 曾产出某后缀当成新模块已具备同样结构。iOS 暂停期间，公开候选如不包含新 iOS 变体，根 metadata 必须与支持表一致且明确是三端试用，不允许“支持四端”营销。

### 8.3 发布门禁

公共发布前另获授权；技术门禁包括：每模块 API dump 非空且差异经审查、许可证/来源、无凭据或本机路径、POM/module 依赖正确、所有声明变体可由仓外消费者解析、对应行为场景通过、至少一个新项目接入实测。制品清单包含适用的 sources、文档/Dokka、签名和校验，具体格式按当次 Central 要求（研究证据 S19）与 KMP 插件实际产物审查。1.0 还需 roadmap 中四端兼容与迁移承诺。签名、命名空间验证、仓库账户和发布作业在后续授权范围内设置，本轮完全未执行。

## 9. 工作包依赖、开放决策与不确定性

依赖顺序：契约 M01 → 状态/核心 M02 → 日志与网络 → 三端消费者 → 生命周期与存储 → SSE → WebSocket → 平台文件能力。SSE/WebSocket 的协议夹具可在公共 HTTP 契约确认后独立准备，但本派发任务由单个 worker 完成，不派生实现任务。数据库只在明确离线场景后进入；iOS 工作独立受暂停门槛约束。

## 9. owner 决策记录（2026-12-04 已确认）

1. **浏览器范围**：只承诺现代 WasmGC 浏览器，不覆盖 Kotlin/JS/DOM、旧浏览器或 SEO；测试矩阵只覆盖指定浏览器。
2. **公开坐标与授权节点**：沿用 group `io.github.asasa868`、`dusk-*` 模块；首个预发布包等实现完成后再由独立任务授权，本轮不执行发布。
3. **关系型存储**：owner 确认存在必须四端离线查询/事务/迁移的真实业务，0.6.0 不再是可选版本；按路线图优先验证 SQLDelight 2.4.1 的四端能力（含 Web Worker/SQLite 持久化），仅在范围收缩时才考虑 Room 备选。具体实体、查询、事务与数据规模在 0.6.0 立项时记录。

iOS 恢复不作为本次待答问题：默认继续暂停，只在未来收到明确恢复指令后进入 0.7.0 相关工作。依赖元数据与官方文档已核实，不等于 Kotlin 2.5.0＋Compose 1.13.0＋全部候选库这一组合已构建或运行；完整未核实项见研究证据。

## 10. alpha01 契约补全（消除审阅阻断 B01/B02）

> 2026-12-04 独立审阅（design-review.zh-CN.md）的 B01/B02 在此冻结；本节优先于前文冲突表述。

### 10.1 事件交付（B01）

- 接纳与排序：`dispatch` 以 store 内部串行互斥锁的获取顺序线性化；并发调用只承诺该顺序。
- 提交：reducer 在锁内执行；成功时状态与 effect 列表在同一临界区产生并提交；reducer 抛错则状态不变、无 effect。
- 输出：effect 通过每 store 一个的有界通道（默认容量 64，必须为正）交给单一事件泵；事件泵按入队顺序向 `effects`（SharedFlow，replay=0、无额外缓冲）发射。投递时刻＝事件泵发射时；此刻活跃订阅者按序收到，不补发、不重放。
- 背压/溢出：`dispatch` 不因订阅者慢而挂起或丢弃状态；通道满时丢弃最旧未投递 effect，并累加 `droppedEffects` 计数（经诊断/快照可读）。事件泵可被慢订阅者阻塞，但内存受通道容量约束。
- 重入：collector 内同步 `dispatch` 合法；dispatch 不等待投递完成，事件泵不持有 store 锁，不形成等待环；重入动作按锁顺序排队。
- 取消：状态提交后调用方取消，不回收已提交状态；未投递 effect 可丢弃，记为正常结果。
- 关闭：`close()` 置 closed、关闭通道并取消事件泵；之后 `dispatch` 抛稳定生命周期异常；未投递 effect 丢弃；close 返回后不再有库内投递。
- 必要工作（网络/持久化等）不得依赖 effect 广播，使用显式服务调用。
- 验收：A-T03 增加多事件顺序、collector 重入、通道满丢弃计数、提交后取消、关闭中发送；有界超时仅作护栏，不作为语义断言。

### 10.2 实例生命周期与所有权（B02）

状态：`New → Configuring → Creating → Ready → Closing → Closed`；创建失败为 `Failed`。

- 创建：先收集/校验配置；校验失败零副作用。按依赖顺序创建；某插件在创建中抛错时，必须先清理自己已获得的局部资源再抛出；框架随后逆序关闭已成功创建的组件，聚合「主失败＋补偿失败列表」。创建期间调用协程被取消：补偿在 NonCancellable 中执行后透传 CancellationException，实例不得进入 Ready。
- 关闭：首个调用者启动唯一关闭过程，运行在独立于调用者的作用域；所有并发/后续调用者等待同一终态；单个等待者取消不取消关闭过程；组件按逆序各关闭一次，单项失败不阻止其余关闭；结果聚合首个失败与全部补偿失败。
- 重入关闭：组件关闭中再次调用 `runtime.close()` 不等待自身，返回 `Closing` 状态或稳定错误，不形成自等待。
- 服务失效：`service()` 与已缓存服务引用在 Closing/Closed 后以稳定生命周期错误失败；关闭后 `snapshot()` 只读返回 Closed，不触发创建。
- 借用资源：框架关闭自己创建的 HttpClient/scope/文件；调用方注入的实例默认借用，不关闭。
- 验收：A-T01/A-T02 增加创建中取消、当前插件部分创建失败、补偿再失败、双重并发关闭、关闭等待者取消、缓存服务关闭后调用、平台调度器释放证据。

### 10.3 随 alpha01 落地（I01–I03）

- I01：`start` 的启动/取消/关闭/完成在同一串行提交边界；执行前取消（取消返回 Job 或父 Job）必须结束为 Cancelled，不停留 Loading；失败映射器抛 CancellationException 必须重新透传，不进入普通失败兜底。新增三个确定性用例。
- I02：alpha01 固定唯一状态与错误模型：`LoadState`＋`DuskFailure`（类别、稳定代码、可展示消息、可选关联编号）；旧 `AsyncState/TaskFailure` 一次性迁移到同一模型，不长期并存两套公开模型；初始化/关闭错误用独立类型并明示边界；超时归属：框架期限→Timeout 类别，底层超时按引擎映射，用户取消→Cancellation 透传。
- I03：诊断默认白名单（类别、代码、时间、阶段、关联编号）；原始异常、消息、堆栈、查询参数、配置快照不进入默认输出；脱敏在进入 sink 前统一执行；受信任诊断入口默认关闭、显式启用、责任在调用方。A-T05 增加异常消息/嵌套原因、混合大小写头、查询参数、快照与自定义 sink 样本。

### 10.4 后续版本修正（I04、I05、N01）

- I04：0.6.0 四端完成显式依赖 0.7.0/iOS 恢复与苹果端数据库验证；恢复前可完成三端实现与 Web 持久化技术验证，但不得宣告 0.6.0 完成；D-T04 的 Web 支持为强制项，缩小范围需重新变更产品契约，不能自动降级。
- I05：有自有接口的模块要求非空 API 基线；`dusk-starter` 为纯聚合例外，以「精确聚合 core/state/logging/network、无 Compose/数据库/测试夹具、各目标变体完整」的依赖基线门禁替代非空 API，负例必须失败。
- N01：alpha01 不发布 `dusk-compose`；现有 `collectAsDuskState` 别名在迁移时移除，0.2.0 交付带生命周期语义的适配，避免空接口模块。
