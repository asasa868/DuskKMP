# 对齐 DuskMVX 2.4.0 差距分析

日期：2026-12-14。参考仓库 DuskMVX 标签 2.4.0，读取修订 2e128df8f6e49108854ffedfcf77ed6dff76b5cf；仅只读参考其 README 特性表、运行时能力及升级指南。DuskKMP 基线为 1616a9bd58388a663a702905e1eef9d578150f06，制品版本保持 0.1.0-alpha01。本表取代本次任务中对旧版 Dawn 矩阵的直接推断，旧研究保留为历史材料。

A 表示已有或近似覆盖；B 表示需新增且跨端可实现；C 表示 Android 专属实现，宿主可自行适配；D 表示与本项目定位不符。A 不等于完全等价，B 的排期不等于已经交付。主线是 Android、Desktop JVM、WasmGC；iOS 暂停交互验收，不用空实现声明支持。

## 摘要与顺序

现有六个模块具备实例装配、所有权、状态任务、日志和基础 HTTP。与参考基线最大的差距是显式覆盖/禁装、重试配置、键值存储契约，以及带同意门控的观测能力。优先实现这四项最小跨端增量，保留 core 不依赖 Compose/Ktor、state 不依赖网络、starter 精确聚合四模块的门禁。存储契约先归 core，内存实现用于会话与测试；持久化、安全密钥与数据库另行选择后端，不能把内存实现宣传成磁盘存储。

| 阶段 | 设计与候选接口 | 验收要点 |
|---|---|---|
| 一，装配 | core 的 DuskBuilder.replace(plugin, configuration)、disable(key) | install 仍拒绝重复；替换仅同一个类型化键；禁装依赖导致配置期失败；配置冻结、逆序释放保持 |
| 二，网络 | network 的 RetryPolicy、NetworkResult、NetworkWithRetry；NetworkWithFailover 为可选受限超时容灾 | 默认一次；错误分类不变；取消透传；单总预算；重放不得重新执行业务配置、泄漏认证或改变编码请求 |
| 三，存储 | core 的 KeyValueStore.get/put/remove/clear、MemoryKeyValueStore、KeyValueCipher、EncryptedKeyValueStore | 挂起操作串行化、实例隔离；加密由宿主注入字节转换与密钥实现；无密码学默认算法、无明文降级 |
| 四，观测 | logging 的 Telemetry、TelemetryConfiguration、DuskTelemetry、TelemetrySink；DebugDiagnostics 只保存白名单诊断 | 默认无同意、不投递不缓存；撤销后丢弃；配置复制；输出端异常可观察；诊断容量有界、禁用零记录 |
| 后续 | 持久存储、离线优先、功能开关、流式网络、认证刷新、导航/生命周期 | 按独立需求与平台行为验收进入，不能只凭 API 草稿声明等价 |

## 本轮落地状态（2026-12-14）

本节只陈述源码和 commonTest 能支撑的状态。「已实现（有对应用例）」表示公开 API 已落地且测试文件存在对应用例，不等于本轮已经执行；「已实现（未直接覆盖）」表示只有源码路径；「仅契约/未交付」表示接口已声明但没有可运行的目标实现或验证证据。iOS 全阶段暂停，任何条目都不代表 iOS 可用。

### 阶段一，装配覆盖与禁装（dusk-core）

落点文件：`modules/dusk-core/src/commonMain/kotlin/io/github/asasa868/dusk/core/Dusk.kt`。测试：`modules/dusk-core/src/commonTest/kotlin/io/github/asasa868/dusk/core/AssemblyTest.kt`、`DuskTest.kt`。

公开 API：`DuskBuilder.install(plugin, configuration)`（既有）、`DuskBuilder.replace(plugin, configuration)`、`DuskBuilder.disable(key)`。

| 原文验收要点 | 状态 | 证据与说明 |
|---|---|---|
| install 仍拒绝重复 | 已实现（有对应用例） | `DuskTest.duplicateNamesIncludingDifferentKeyObjectsFailBeforeCreation`：重复标识在配置阶段失败，资源创建数为零 |
| 替换仅同一个类型化键 | 已实现（有对应用例） | `AssemblyTest.replaceCreatesOnlyTheFinalConfigurationAndClosesItOnce` 只创建最终配置；`swallowedReplacementErrorStillInvalidatesTheBuilder` 与 `disabledDependencyAndForeignReplacementFailWithoutCreatingResources` 拒绝未安装或不同键 |
| 禁装依赖导致配置期失败 | 已实现（有对应用例） | `AssemblyTest.disabledDependencyAndForeignReplacementFailWithoutCreatingResources`：残留依赖在冻结解析阶段报错，未创建资源 |
| 配置冻结、逆序释放保持 | 已实现（有对应用例） | `DuskTest.configurationIsFrozenAndBuilderCannotBeReused` 验证冻结后拒绝继续收集；`dependenciesDetermineOrderAndOwnedResourcesCloseInReverse` 验证逆序释放；`AssemblyTest` 验证重复关闭只释放一次 |

未交付/未验证：没有全局替换或跨实例接管；`replace` 要求服务键已安装且类型化键相等，同名但不同类型的键不能替换；不新增延迟依赖图。

### 阶段二，网络重试与受限容灾（dusk-network）

落点文件：`modules/dusk-network/src/commonMain/kotlin/io/github/asasa868/dusk/network/NetworkResult.kt`、`Failover.kt`、`NetworkRetry.kt`、`Network.kt`。测试：`modules/dusk-network/src/commonTest/kotlin/io/github/asasa868/dusk/network/NetworkTest.kt`。

公开 API：`NetworkResult.Success/Failure`、`networkResult`、`RetryPolicy`、`retryNetwork`、`NetworkRetryConfiguration`、`NetworkWithRetry`、`DuskFailoverPolicy`、`NetworkWithFailover`、`NetworkFailoverConfiguration`；`NetworkException.diagnostic` 为新增只读属性。

| 原文验收要点 | 状态 | 证据与说明 |
|---|---|---|
| 默认一次 | 已实现（有对应用例） | `RetryPolicy.maxAttempts` 默认 1；`retryNetworkHonorsAttemptLimitAndDefaultSingleAttempt` 断言默认只调用一次 |
| 错误分类不变 | 已实现（有对应用例） | `retryNetwork` 只在 `FailureCategory.TIMEOUT` 的 `NetworkException` 上重试，其余类别原样抛出；既有分类用例保持；容灾不重写异常模型 |
| 取消透传 | 已实现（有对应用例） | `retryNetworkRetriesOnlyTimeoutAndPreservesCancellationAndBusinessFailure`、`networkResultCapturesOnlyStructuredNetworkFailures` 断言取消原样传播；容灾与重试插件同样直接抛出取消，但没有独立用例 |
| 单总预算 | 已实现（重试用例覆盖；容灾未单独覆盖） | `retryNetwork` 用 `withTimeoutOrNull(totalTimeoutMillis)` 覆盖整个重试循环，`retryNetworkStopsWhenTotalBudgetExpires` 覆盖预算耗尽并断言最后一次超时的关联号保留；`NetworkWithRetry` 的每次尝试共享 `RetryPolicy.totalTimeoutMillis`，`networkWithRetrySharesOneTotalBudgetAcrossAttempts` 覆盖；`NetworkWithFailover` 沿用一次请求的 Ktor 请求超时，未单独覆盖多备地址尝试耗尽总预算的场景 |
| 重放不得重新执行业务配置、泄漏认证或改变编码请求 | 已实现（有对应用例） | `failoverUsesExplicitBackupAndPreservesFrozenPathQueryAndOrdinaryHeaderMultiplicity` 断言调用方配置只执行一次、编码路径与查询逐字一致、普通重复头保留、Authorization 与 Cookie 默认移除；`networkWithRetryReplaysFrozenBodylessReadsAndRunsCallerConfigurationOnce` 断言重试请求地址与普通头一致且调用方配置只执行一次；`existingNetworkPluginKeepsThePrimaryDestinationAndRepeatedHeaders` 断言原插件目的地不变 |
| `NetworkWithFailover` 为可选受限超时容灾 | 已实现（有对应用例） | 仅连接、套接字和请求超时三类重试；只重放无请求体的 GET/HEAD；备地址必须为唯一 HTTPS 来源且不含路径、查询、片段与凭据；除 Authorization、Cookie 外，名称含 auth、token、key、secret、password、credential、session 等片段的头默认移除；`failoverUsesExplicitBackupAndPreservesFrozenPathQueryAndOrdinaryHeaderMultiplicity` 断言 X-Api-Key、X-Auth-Token、X-Session-Id 被移除而普通头保留，`failoverConfigurationRejectsCustomOrInsecureTransportsBeforeCreation` 验证非法组合在创建资源前失败 |
| 可选 `NetworkWithRetry` 传输层重试 | 已实现（有对应用例） | 安装时要求 `maxAttempts > 1`，与 `Network`、`NetworkWithFailover` 共用服务键因而不能同时安装，并拒绝借用宿主共享客户端；只重试无请求体 GET/HEAD 的连接、套接字与请求超时；`networkWithRetryKeepsNonTimeoutAndBodyRequestsSingleShot` 断言 HTTP 与带体请求只执行一次；`networkRetryRejectsTrivialPolicyAndCoexistsWithNoOtherNetworkPlugin` 覆盖安装约束 |

未交付/未验证：没有真实多主机 DNS/TLS 跨端验收，iOS 暂停；不做质量阈值切换、自动域名发现、跨配置更新重试或任意客户端注入；GET/HEAD 之外的方法、带体请求和不可识别失败不重放。

### 阶段三，键值存储（dusk-core）

落点文件：`modules/dusk-core/src/commonMain/kotlin/io/github/asasa868/dusk/core/KeyValueStore.kt`。测试：`modules/dusk-core/src/commonTest/kotlin/io/github/asasa868/dusk/core/KeyValueStoreTest.kt`。

公开 API：`KeyValueStore.get/put/remove/clear`、`MemoryKeyValueStore`、`KeyValueCipher.encrypt/decrypt`、`EncryptedKeyValueStore`。

| 原文验收要点 | 状态 | 证据与说明 |
|---|---|---|
| 挂起操作串行化、实例隔离 | 已实现（有对应用例） | 内存实现和加密装饰器都用互斥锁串行化；`memoryStoreIsIsolatedSerializesConcurrentWritesAndRejectsClosedCalls` 覆盖 100 个并发写入、两实例隔离与关闭后拒绝 |
| 加密由宿主注入字节转换与密钥实现 | 仅契约/未交付 | `KeyValueCipher` 以字符串承载密文，字节编码、密钥与密文版本由宿主实现；没有 Android Keystore、桌面密钥服务或 WebCrypto 实现，测试密码器只是可观测替身 |
| 无密码学默认算法、无明文降级 | 已实现（装饰器层有对应用例） | `EncryptedKeyValueStore` 不提供默认算法；加密在写入委托存储之前完成，`encryptionFailureDoesNotWritePlaintextAndOwnedBackendCloses` 断言加密失败后底层无值、解密认证失败抛异常；测试不构成真实密码学证据 |

未交付/未验证：持久化后端没有引入，内存实现不是磁盘存储；没有跨进程事务、TTL、二进制值或平台安全密钥。契约注意：加密装饰器要求命名空间与键都不含冒号，避免 `namespace + ":" + key` 拼接歧义，`namespaceAndKeysRejectColonSeparators` 覆盖构造与写入时的拒绝；借用后端的 `clear` 只删除本装饰器观察并登记过的键，这是当前契约而非全量清库。

### 阶段四，观测与诊断（dusk-logging）

落点文件：`modules/dusk-logging/src/commonMain/kotlin/io/github/asasa868/dusk/logging/Telemetry.kt`、`DebugDiagnostics.kt`。测试：`modules/dusk-logging/src/commonTest/kotlin/io/github/asasa868/dusk/logging/TelemetryTest.kt`、`DebugDiagnosticsTest.kt`。

公开 API：`Telemetry`、`TelemetryConfiguration`、`DuskTelemetry`、`TelemetrySink`、`TelemetryEvent`、`DebugDiagnostics`。

| 原文验收要点 | 状态 | 证据与说明 |
|---|---|---|
| 默认无同意、不投递不缓存 | 已实现（有对应用例） | `consentDefaultsOffAndRevocationDiscardsWithoutBackfill` 断言默认无同意且事件不落输出端；`noSinkAndDisabledConfigurationNeverBecomeConsented` 断言缺输出端或禁用时授权无效 |
| 撤销后丢弃 | 已实现（有对应用例） | 同一用例撤销后不投递，重新授权也不补发撤销期间事件 |
| 配置复制 | 已实现（有对应用例） | `mutableRedactionConfigurationIsFrozenAtInstallation` 断言安装后修改宿主集合不影响已冻结的敏感键与值 |
| 输出端异常可观察 | 已实现（有对应用例） | `sinkFailurePropagatesWithoutBufferingOrDisablingLaterEvents` 断言异常向调用方传播、没有隐式队列，且后续事件仍可投递 |
| 诊断容量有界、禁用零记录 | 已实现（有对应用例） | `DebugDiagnosticsTest` 覆盖默认禁用、容量默认 128、满了淘汰最旧、快照独立、容量必须为正；`concurrentRecordsKeepCapacityAndSnapshotsStayIndependent` 覆盖并发写入后的容量与快照独立性 |

未交付/未验证：不做自动 UI/网络/设备采集、崩溃 SDK、持久队列或离线回放；`DebugDiagnostics` 使用原子状态更新，并发读写安全、快照不可变，但仍是进程内白名单缓冲，没有请求正文、URL 或头部捕获和持久化；是否启用必须由宿主构建常量控制且默认关闭。

聚合侧补充：`dusk-starter` 仍无生产运行时源码，本轮 `StarterTest` 额外验证 `Telemetry.key` 与 `MemoryKeyValueStore` 通过 api 依赖可见且不会被自动安装。本轮已重新生成 core/logging/network 的 api 基线并执行 checkKotlinAbi 通过（state 无接口变化同样通过；starter 无运行时源码，不生成 ABI 基线），基线改动仍在工作树未提交。

## 全量能力映射

| 编号 | 参考能力 | 分类与 DuskKMP 落点 | 差距、取舍与优先级 |
|---|---|---|---|
| 01 | Application/initialize 入口、幂等 | A，core Dusk.create | 实例独立且可关闭，无全局 Application；每次显式创建新实例，非全局幂等；保持 |
| 02 | install/replace/disable、配置冻结 | A+B，core DuskBuilder | 已有安装、冻结与校验；阶段一补显式覆盖/禁装，优先 |
| 03 | STARTUP/DEFERRED 两阶段、进程策略 | B+C，core/Android 宿主 | 跨端采用宿主显式创建与同意门控；不假装有 Android 多进程语义；暂不增加延迟依赖图 |
| 04 | 脱敏 snapshot、回滚、容器替换 | A，core DuskRuntime | 已有标识快照、生命周期、逆序释放及失败补偿；无全局替换，保持实例隔离 |
| 05 | 零反射 DI、put/lazyPut/factory/find | A+B，core ServiceKey/DuskContext | 仅已声明依赖的类型化服务，不是通用 DI；不扩展为任意对象容器 |
| 06 | ViewModel 不可变状态、一次性效果 | A，state StateStore/Reducer | 活动订阅者广播，无订阅者丢弃且不重播；与页面基类不等价，文档已有交付语义 |
| 07 | PageController/PageListController、恢复 | B，state 后续可选适配 | 当前 CoroutineTask 支持加载/成功/失败/取消，分页/进程死亡恢复没有实现；P2 |
| 08 | ActivityContract、多 Activity 页面基类 | C，Android 宿主 | 不在 commonMain 复刻 Intent、Activity 或 ViewModel 基类；本轮不做 |
| 09 | PermissionRequester | C，按实际平台权限能力 | 浏览器/iOS 权限不同，拒绝伪造统一 Android 权限 API；本轮不做 |
| 10 | NetworkMonitor/isConnected | B+C，宿主网络状态适配 | 可达性仅提示，不能当成请求成功保证；P2，不内置 Wi-Fi 扫描 |
| 11 | DuskClock、调度器 | A，core DuskEnvironment | 已有墙钟、单调时间源、工作调度器注入，保持 |
| 12 | OfflineFirstResource 三策略、TTL、单飞 | B，未来 storage/state 集成 | 无缓存、TTL 或单飞刷新资源；须先验持久后端；P2 |
| 13 | RetryPolicy 指数退避 | B，network 阶段二 | 新增显式总尝试次数、退避与总期限，默认不重试；不得重放非幂等请求 |
| 14 | FeatureFlags 四级优先级 | B，未来 core/storage | 当前无开关层级；先存储后开关，P2 |
| 15 | 强类型导航栈、分栏、守卫、结果 | B，未来可选导航模块 | dusk-compose 当前无实现，不把 Compose 导航引入 core；P2 |
| 16 | 深链、H5 路由、注册表、三级合并 | B+C，未来导航与平台宿主 | URI 契约可跨端，WebView/JSBridge 平台专属；本轮不做 |
| 17 | 凭据登录、生物识别 | C，宿主平台认证 | 不引入认证或生物识别 SDK；失败/取消模型可复用 DuskFailure，但不宣称认证已支持 |
| 18 | 系统 PhotoPicker | C，Android 源集/宿主 | 图片选择属于宿主能力；本轮不做 |
| 19 | 逐应用语言与主题 | B+C，Compose/宿主 | 当前示例主题不是公共 API；语言列表与 Android 系统设置不搬到 core；P2 |
| 20 | 播放器状态机、媒体缓存、焦点、Surface | C+D | 与基础 KMP 库定位冲突，不做媒体框架；宿主自选 Media3 等 |
| 21 | MediaSessionService、后台播放 | C+D | Android 服务管理，明确不做 |
| 22 | CameraX、预览、拍照录像、帧分析 | C+D | 不做相机框架、MediaStore 或 EXIF 方向管线 |
| 23 | 更新下载、SHA/包名/版本校验、安装 | C+D | APK 安装只适用于 Android，宿主负责；不合并安装权限 |
| 24 | WorkManager、断点下载、离线写队列 | C+B | Android 后台执行不跨端复制；离线队列另立可持久恢复契约，P3 |
| 25 | 组合网络、客户端所有权、原生配置 | A，network | Ktor 平台引擎，自建/借用关闭已有测试；无 MVX OkHttp 单坐标耦合 |
| 26 | 信封声明、Success/Api/Network/Serialization | A+B，network/core | 完整 DTO 与显式 getAdapted，DuskFailure 分类；阶段二增值类型结果，不猜信封字段 |
| 27 | kotlinx.serialization | A，network | 保持项目 1.13.0，未知字段策略由宿主配置 |
| 28 | SSE | B，未来 network 流式 API | 未实现；冷流、EOF/取消/重连必须实测；P2 |
| 29 | WebSocket | B，未来 network 会话 | 未实现；浏览器头/ping 限制须暴露；P2 |
| 30 | FileTransfer | B+C，未来文件能力 | 浏览器文件权限/句柄不等于本地路径；P2 |
| 31 | TokenAuthenticator 并发单飞刷新 | B，未来 network auth 适配 | 未实现；认证递归、刷新失败与取消需独立契约；P2 |
| 32 | KeyValueStore | B，core 阶段三 | 字符串键值与内存实现先行，持久化后端不默认引入；P1 |
| 33 | DataStoreKeyValueStore、惰性实例 | B，未来可选 storage 模块 | 不能在当前六模块中暗加持久化依赖；Android/Desktop/Web 后端待验证 |
| 34 | EncryptedKeyValueStore/Tink/Keystore | B+C，core 宿主加密 SPI | 公共装饰器只收发密文并绑定键作为关联数据；不自造算法、不提供浏览器明文替代；平台密钥实现暂不交付 |
| 35 | 加密 Cookie hydrate/clear/flush、多域匹配 | B+C，未来 network/session | 浏览器 Cookie 由浏览器安全模型管理，不能读取 HttpOnly；不复制 OkHttp CookieJar；P2 |
| 36 | Room 注册、惰性建库、主线程限制 | B+C，未来数据库模块 | 无数据库公共 API；四端数据库按既有研究另立验证，P2 |
| 37 | ComposeActivity/OverlayHost、snackbar/dialog/loading | B+C，compose 后续 | 不能把空 dusk-compose 当覆盖；生命周期与反馈宿主 P2 |
| 38 | Toast 兜底 | C，Android 宿主 | 系统 Toast 不跨端；本轮不做 |
| 39 | ScreenHost 生命周期收集、效果/曝光去重 | B，compose 后续 | 当前示例使用标准收集；公共生命周期适配与曝光 P2 |
| 40 | SafeWebView、安全策略、JSBridge、CustomTabs | C+D | 不做 WebView 容器；不合并清单、不建本地文件桥 |
| 41 | TestHarness、FakeStore/Monitor/Permission/Clock、Recorder | A+B，各模块 commonTest | 已有隔离实例、注入时钟/引擎/调度器；内存存储可作 fake，无独立 testing 制品；不承诺不存在的平台 fake |
| 42 | 通知渠道/分组、ensureDefaults、重要性结果 | C，Android 可选源码 | 不合并通知权限，不做跨端相同渠道承诺；本轮不做 |
| 43 | FileProvider 白名单文件分享/读取授权 | C，Android 宿主 | 不合并 Provider；桌面/浏览器需不同用户手势与文件能力；本轮不做 |
| 44 | 域名容灾、冷却、半开、备域路径、幂等键 | B，network 阶段二子集 | 仅显式 HTTPS 备用来源与可识别超时；不做冷却/半开、DNS 切域、POST 重放或备路径前缀。未知/TLS 失败不可切域，凭据需显式授权 |
| 45 | 图片压缩/旋转/EXIF | C+D | 原图只读原则可借鉴，媒体图片处理本轮明确不做 |
| 46 | Telemetry 同意门控、业务/页面事件、崩溃 SPI | B，logging 阶段四 | 默认无同意、无回放，显式业务事件；自动采集、崩溃 SDK、持久队列不做 |
| 47 | JankStats、TTFD、Compose 曝光 | C+B | Android 性能钩子不跨端复制；Compose 曝光需要布局与生命周期契约，后续 P2 |
| 48 | Push 延迟激活、厂商 SPI、点击路由、通知权限 | C+D | 零厂商 SDK，不内建推送系统或 Token 采集；宿主自行实现 |
| 49 | Debug 抓包、体积限制、环形缓冲 | A+B，logging/core 阶段四子集 | 仅显式白名单诊断有界存储，无请求正文/URL/头捕获；宿主以构建常量开关，默认关闭 |
| 50 | Debug 运行期 Base URL/开关覆盖、本地数据面板 | B+C | 不做隐式变更、数据枚举、敏感值展示；冻结配置不支持跨更新重试 |
| 51 | 诊断导出脱敏、Release 零激活 | A+B，core/logging | 已有标识快照与日志脱敏；新增诊断只含枚举式字段与显式关联号。KMP 库无法推断宿主 Release，必须由宿主常量控制且默认关闭 |
| 52 | Baseline Profile/Macrobenchmark | C，Android 工程配方 | 性能指标属于宿主实测，本轮不复制工具链 |
| 53 | MMKV 基准与 16KB、Hilt IntoSet | C+D | 不增加 MMKV/Hilt/Tink 厂商依赖；基准结果不能套用本项目 |
| 54 | 定位/分享/支付插件模板、崩溃/推送适配配方 | C+D | 示例配方不是跨端基础库能力，不自动引入 SDK |
| 55 | 单坐标、JitPack、发布与回退 | D | DuskKMP 多模块坐标、版本与发布授权独立；不复制 DuskMVX 构建桥、坐标或流水线 |
| 56 | 升级兼容、API 只增、无清单新增权限 | A，ABI 与依赖门禁 | 保留既有构造器/签名、显式新插件；更新 Android/JVM/klib 基线，执行门禁；不发布 |

## 统一契约与验证

以上阶段共享既有 DuskFailure、DuskResource、DuskPlugin、DuskEnvironment，不建立第二套错误/全局容器。阶段一至四分别补正常、边界、异常用例，随后执行活跃三端模块测试、示例构建、ABI 与依赖门禁。dusk-starter、dusk-compose 无生产运行时源码，不能把空测试统计成能力；starter 以聚合与消费者验证，compose 保持未发布。

加密候选采用宿主注入 KeyValueCipher，避免用 expect/actual 编译桩伪造平台安全存储；未来 Android 使用 Keystore、Desktop 使用系统密钥服务、Web 使用 WebCrypto 的可导出性与安全上下文各自验证，缺后端时明确不能持久化凭据。软质量阈值、跨配置更新重试、域名授权粒度不是参考基线可直接推导的默认值，本次只冻结实例配置、显式来源授权，不实现这些未定义语义。

最终执行记录、实际测试数、未验证项和建议提交拆分写入 build/duskkmp-2.4-alignment-report.md；README 已按本轮实测同步（JVM 131、Android host 128、WasmGC 132，合计 391），上一轮 Windows 记录单独标注，不冒充本次结果。

