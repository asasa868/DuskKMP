# 0.1.0 候选公开接口、错误码与迁移审查

审查日期为 2026-12-07。当前仓库制品版本保持 0.1.0-alpha01；alpha02 和 0.1.0 是内部工作包阶段，未公开发布。没有额外公共兼容包袱，仍需保存可审查的接口差异与迁移说明；候选通过不自动授权标签、提交、推送或公共仓库发布。2026-12-14 补充 DuskMVX 2.4.0 对齐新增的装配、网络重试、键值存储与观测接口，原有审查结论保留。

## 公开面与基线

| 模块 | 公开职责 | 基线与本次差异 |
|---|---|---|
| dusk-core | Dusk/create、类型化插件/服务键、生命周期与所有权、环境/时间/调度器、安全失败与诊断模型、键值存储契约 | Android/JVM/多平台三份既有基线；新增公开类型 `DuskBuilder.replace`、`DuskBuilder.disable`、`KeyValueStore`、`MemoryKeyValueStore`、`KeyValueCipher`、`EncryptedKeyValueStore`，既有签名不变；本轮已重新生成 Android/JVM/多平台 api 基线并通过 checkKotlinAbi（工作树未提交） |
| dusk-state | StateStore、Reducer、StoreUpdate、CoroutineTask、LoadState | Android/JVM/多平台三份既有基线；本轮不增加或修改库接口，checkKotlinAbi 通过 |
| dusk-logging | 显式 Logging、配置、输出端、级别与已脱敏事件、显式遥测与白名单诊断 | Android/JVM/多平台三份既有基线；新增公开类型 `Telemetry`、`TelemetryConfiguration`、`DuskTelemetry`、`TelemetrySink`、`TelemetryEvent`、`DebugDiagnostics`，既有 Logging 接口不变；本轮已重新生成 Android/JVM/多平台 api 基线并通过 checkKotlinAbi（工作树未提交） |
| dusk-network | 显式 Network、配置、DuskNetwork、完整 DTO/显式适配、平台 HttpClient 工厂与 NetworkException、重试预算、值类型结果、传输层重试与可选域名容灾 | alpha02 源码已存在，HEAD 基线尚未覆盖新增类型；新增公开类型 `NetworkResult`、`networkResult`、`RetryPolicy`、`retryNetwork`、`NetworkRetryConfiguration`、`NetworkWithRetry`、`DuskFailoverPolicy`、`NetworkWithFailover`、`NetworkFailoverConfiguration`，`NetworkException` 增加只读 `diagnostic`；本轮已按受测源码重新生成 Android/JVM/多平台基线并通过 checkKotlinAbi（工作树未提交） |
| dusk-starter | 精确 API 聚合 core/state/logging/network | 没有独立运行时与服务门面；以 api 依赖聚合，本轮 `StarterTest` 额外验证 `MemoryKeyValueStore` 与 `Telemetry.key` 通过聚合可见且不被自动安装；候选元数据门禁继续代替非空接口文件；无运行时源码，不生成 ABI 基线 |
| dusk-compose | 后续生命周期适配预留位置 | 0.1.0 不发布，不作为消费者接入条件，不给空模块制造公开 API |

核心与状态公开接口不含 Activity/Context、文件、窗口或平台客户端。网络的高级配置明确暴露 Ktor HttpClient、请求配置与序列化接口，因此这些依赖使用 api，并成为兼容性审查的一部分；不能在小版本中无说明地替换其类型。公共基线位于各自 api/ 目录，平台支持仍限于有实际制品与行为证据的目标。iOS 暂停，不能从历史 source set 推导可用声明。

## 安全错误类别与稳定代码

| 类别 | 框架稳定代码 | 语义 |
|---|---|---|
| UNKNOWN | task_failed | 未提供映射器或映射器自身失败的安全兜底 |
| TIMEOUT | task_timeout | CoroutineTask 显式设置的整体期限到达 |
| TIMEOUT | network_timeout | 网络整体请求期限或引擎请求超时 |
| TIMEOUT | network_connect_timeout | 引擎连接超时 |
| TIMEOUT | network_socket_timeout | 引擎读取超时 |
| HTTP | http_状态码，例如 http_500、http_404 | 非 2xx 响应，代码保留实际状态码；不公开响应正文 |
| DECODING | network_decoding | JSON 非法、缺必填字段或模型解码失败 |
| TRANSPORT | network_transport | 连接拒绝、断网、浏览器 CORS 拒绝等传输失败 |
| PLATFORM_UNSUPPORTED | network_unsupported | 平台或引擎明确不支持请求 |
| BUSINESS | 由业务适配器约定，例如 profile_denied | 框架不猜业务信封字段或业务成功码，不建立虚构的统一业务代码全集 |

类别以 FailureCategory 的七个枚举值为准，DuskFailure 同时含可展示消息和可选关联编号。业务自行建立代码表，避免把默认英文异常消息当稳定代码。用户取消使用 CancellationException 和 LoadState.Cancelled，既不是 DuskFailure 类别，也没有普通失败代码。

初始化、生命周期与关闭不塞进业务失败模型：DuskInitializationException 有 CONFIGURATION/INSTALLATION 阶段、pluginName、回滚失败键；DuskLifecycleException 有 phase；DuskCloseException 有 failedKeys。错误定位应读取这些结构化字段，原始原因仅进入显式受信任诊断。默认日志不包含原始异常、堆栈、配置、请求参数或正文。

## 网络容灾契约（候选）

现有网络模块按 P0 的 HTTP、请求头、拦截器、超时、取消和结构化失败闭环继续演进。域名容灾以新插件 `NetworkWithFailover` 显式启用，不得改变既有 `Network` 插件的请求目的地、路径、查询、头部或重定向行为。实施验收必须对同一原始请求分别断言旧插件的原目标与新插件的备目标，并逐字比较编码路径及查询；重复请求头按原顺序和数量保留。

接入采用新的配置包装，不改既有 `NetworkConfiguration` 构造器或 `Network` 插件：

~~~kotlin
install(
    NetworkWithFailover,
    NetworkFailoverConfiguration(
        network = NetworkConfiguration("https://api.example.com"),
        policy = DuskFailoverPolicy(
            backupBaseUrls = listOf("https://api-backup.example.com"),
        ),
    ),
)
~~~

候选策略仅接受调用方逐一声明的 HTTPS 备地址，不做 DNS 自动发现、按网络质量切换或 HTTP 状态码切换。当前仅允许无请求体的 GET/HEAD 在已声明地址间尝试；仅连接、套接字与请求超时这三类可识别失败会重试，DNS、取消、解码、业务、HTTP、TLS/证书和其它未识别失败均不重试。所有尝试属于同一个请求快照和一个整体超时预算，保留调用方设置的请求级超时，不因每次尝试重置总期限。一次请求的总预算由 `NetworkConfiguration.requestTimeoutMillis` 决定，默认套接字与请求超时同为 15 秒；读超时可能耗尽整个预算而无法切换备地址，需要套接字级容灾时应显式调低 `socketTimeoutMillis` 或调高 `requestTimeoutMillis`，为单次尝试留出切换余量。重定向关闭；只允许默认平台引擎和默认 TLS 校验，配置容灾时拒绝注入客户端、工厂或原生客户端配置。

备地址授权按精确 URL 白名单解释：仅重放到应用提供的 HTTPS 主机，不把未显式声明的域名视为可信。普通头的名称、值与重复顺序保持不变；名称按连字符、下划线、点或空格切分后含 authorization、cookie、auth、token、key、secret、password、credential(s)、apikey、session 片段的头默认一律不转发（例如 X-Api-Key、X-Auth-Token、X-Session-Id），其中只有 Authorization 与 Cookie 可由 `forwardSensitiveHeaders` 逐项显式授权；Proxy-Authorization 与 Host 永不转发。调用方 configure 只执行一次，重试直接发送冻结后的请求，不再运行认证或业务配置逻辑。配置容灾时禁止明文、借用客户端、客户端工厂、自定义客户端插件以及请求级来源改写；不符合边界时初始化或该请求明确失败，不能静默削弱 TLS/重定向保证。

每个 NetworkException 另外携带独立的只读 DuskDiagnostic（网络域、稳定错误码、就绪阶段与请求关联号）；诊断值属于单个失败对象，不写入共享“最近错误”槽，因此并发请求不会互相覆盖关联信息。

本次无法由既有 P0 证据决定“软质量下降”的量化阈值，也没有足够契约定义跨配置更新重试的原子性与终止语义。故本候选不含质量阈值或跨更新重试；后者保持实例配置冻结，同一次请求仅使用其开始时的配置。未来如需改变，必须分别新增可审查的质量指标、域名授权范围和配置版本边界用例，不得与本次硬失败容灾混为一个默认行为。

## 装配覆盖与禁装契约

公开 API 为 `DuskBuilder.install(plugin, configuration)`、`DuskBuilder.replace(plugin, configuration)`、`DuskBuilder.disable(key)`，运行时读取仍走 `DuskRuntime.service(key)` 与 `snapshot()`。

默认行为：`install` 以组件标识去重，重复安装立即失败；`replace` 只接受已登记且相等的类型化服务键，先移除旧登记再按新配置安装，旧配置不会创建资源；`disable` 对已登记键幂等，对未登记键不产生作用。构建器在冻结后或任意一次收集失败后永久失效，即使调用方捕获异常，最终创建仍失败。冻结阶段先执行全部 `validate`，再解析依赖并拒绝缺依赖或依赖环；资源按依赖顺序创建，框架拥有的资源逆序释放。

边界与禁止事项：替换只发生在配置收集阶段，不提供运行时热替换、全局默认实例或跨实例容器接管；不能用 `disable` 绕过依赖校验，被依赖的键禁装会在冻结阶段失败；同名但不同类型的服务键不能互相替换或禁装。

宿主注入点：在 `Dusk.create(environment) { ... }` 的配置块中声明安装、替换与禁装；插件实现提供 `freeze`、`validate`、`create`；环境通过 `DuskEnvironment` 注入时钟、调度器与关闭预算。

## 重试与结果契约

公开 API 为 `NetworkResult.Success/Failure`、`networkResult`、`RetryPolicy`、`retryNetwork`、`NetworkRetryConfiguration(network, retryPolicy)`、`NetworkWithRetry`。`RetryPolicy` 默认 `maxAttempts = 1`、`initialDelayMillis = 100`、`maxDelayMillis = 2_000`、`totalTimeoutMillis = 15_000`；尝试次数限制在 1 到 100，最大等待不得小于初始等待，整体期限必须大于零。

默认行为：`retryNetwork` 在 `totalTimeoutMillis` 内执行宿主提供的操作，只重试类别为 `TIMEOUT` 的 `NetworkException`，其余失败类别原样抛出；取消异常保持协程语义；非 `NetworkException` 的程序错误不会被捕获或转换。每次重试等待从初始值翻倍，达到上限后保持最大值。整体预算耗尽时抛出最后一次捕获的 `TIMEOUT` 异常，保留其 `correlationId` 与具体错误码；只有在任何超时记录产生前预算就已耗尽时，才回退为通用的 `network_timeout` 失败。`networkResult` 只捕获 `NetworkException` 并返回 `NetworkResult.Failure`，其余异常继续传播。

`NetworkWithRetry` 是显式安装的网络插件，与 `Network` 共用服务键，因此不能与 `Network` 或 `NetworkWithFailover` 同时安装；安装时要求 `maxAttempts > 1`，并在校验阶段拒绝借用宿主共享客户端（`network.client` 必须为空），只接受默认平台客户端，或由宿主 `clientFactory` 创建、`configureClient` 配置且由框架关闭的客户端。它只在传输层重放冻结后的无请求体 GET/HEAD 请求，调用方 `configure` 在上游请求管线只执行一次，重试不会重新运行认证或重新编码地址。只有连接超时、套接字超时和请求超时三类引擎异常会重试，HTTP、解码、业务、取消及其它传输失败保持原语义；每次尝试共享 `totalTimeoutMillis` 总期限，等待按指数退避且有上限。预算耗尽后由服务层映射为 `TIMEOUT` 类别失败，直接使用底层客户端的调用方会看到原始超时异常。

两者的区别如下：

| 维度 | `retryNetwork` | `NetworkWithRetry` |
|---|---|---|
| 形态 | 通用挂起函数，由宿主主动包裹操作 | Dusk 插件，安装在该实例的传输管线 |
| 重试对象 | 宿主声明可重复的任意操作 | 无请求体的 GET/HEAD 传输请求 |
| 重放边界 | 宿主保证幂等、请求体可重放与认证副作用 | 框架重放冻结请求，调用方配置只执行一次 |
| 失败范围 | 所有 `TIMEOUT` 类别的 `NetworkException` | 连接、套接字与请求超时三类引擎异常 |
| 总期限 | `totalTimeoutMillis` 覆盖整个重试循环 | 每次尝试共享 `RetryPolicy.totalTimeoutMillis` |
| 安装约束 | 每次调用显式传策略，无安装约束 | `maxAttempts > 1`，不能与 `Network`、`NetworkWithFailover` 同装，且拒绝借用宿主共享客户端 |
| 返回值 | 操作的原值或原异常 | 仍经 `DuskNetwork.get`，失败为 `NetworkException` |

边界与禁止事项：`retryNetwork` 的待重试操作必须由宿主保证幂等、请求体可重放且认证副作用可控，框架不检查 HTTP 方法或请求体；该辅助函数不冻结请求、不重新执行认证或业务配置。`NetworkWithRetry` 只接受无请求体的 GET/HEAD，不对带体请求、POST 或其它方法做重放；它与容灾插件互斥，也不能借用宿主共享客户端，不能在同一实例叠加。两者都不提供结果缓存、后台重试队列或隐式调度，也不会把程序错误伪装成网络失败。

宿主注入点：调用方按操作幂等性显式传入 `RetryPolicy`，并用 `networkResult` 决定是把结构化失败交给页面还是继续抛出；需要传输层重试时安装 `NetworkWithRetry` 并显式声明尝试次数与期限；关联号通过既有 `correlationId` 传递。

## 键值存储契约

公开 API 为 `KeyValueStore.get(key)`、`put(key, value)`、`remove(key)`、`clear()`，以及 `MemoryKeyValueStore`、`KeyValueCipher.encrypt/decrypt`、`EncryptedKeyValueStore(delegate, cipher, ownership, namespace)`。存储接口继承 `DuskResource`，关闭后再次调用抛 `DuskLifecycleException`。

默认行为：键为空白或包含冒号时拒绝；命名空间不能为空白或包含冒号，构造装饰器与每次键操作都会以 `IllegalArgumentException` 拒绝非法输入，避免 `namespace + ":" + key` 的拼接歧义。缺失键返回空值，删除不存在的键幂等；内存实现以互斥锁串行化挂起操作，实例之间互不共享，关闭时清空并拒绝后续访问。加密装饰器不隐藏键名，实际存储键为 `namespace + ":" + key`，`namespace` 默认 `dusk`；加密在写入委托存储之前完成，加密失败不会写入明文，解密认证失败必须抛异常；框架不提供默认密码学算法。

边界与禁止事项：当前只有字符串键值和内存实现，不能把内存实现宣传为磁盘存储；没有跨进程事务、TTL、二进制值、自动迁移或密文版本协商；`EncryptedKeyValueStore` 不降级读取明文，算法、密钥、字节编码与密文版本全部由宿主负责。拥有关系为 `OWNED` 时，`clear` 与 `close` 会作用到委托后端；为 `BORROWED` 时，`clear` 只删除本装饰器观察并登记过的键，`close` 不关闭委托后端。

宿主注入点：宿主实现持久化 `KeyValueStore` 与 `KeyValueCipher`，使用平台密钥服务管理密钥，并根据生命周期选择 `ResourceOwnership` 与命名空间。

## 观测与诊断契约

公开 API 为 `Telemetry`、`TelemetryConfiguration(consent, enabled, sink, sinkOwnership, sensitiveKeys, sensitiveValues)`、`DuskTelemetry.hasConsent/setConsent/track`、`TelemetrySink.emit/close`、`TelemetryEvent(name, properties, occurredAt)`，以及 `DebugDiagnostics(enabled, capacity)` 的 `record/snapshot/clear`。

默认行为：同意默认关闭，且只有 `consent`、`enabled` 与输出端同时成立才会真正投递；未同意或已撤销时 `track` 直接丢弃，不缓存、不回放，重新授权也不补发撤销期间的事件。事件名与属性名有格式约束；内置拒绝 `authorization`、`cookie`、`password`、`token`、`secret`、`apikey`、`url`、`uri`、`body` 等字段，并可追加宿主敏感键与敏感值，敏感值替换为 `[已脱敏]`；事件时间来自注入时钟。输出端为同步回调，异常向 `track` 调用方传播，不写入隐式队列，也不会禁用后续事件；`OWNED` 输出端随运行时关闭且只关闭一次，`BORROWED` 输出端不由框架关闭。`DebugDiagnostics` 默认禁用、容量默认 128 且必须大于零，禁用时零记录，启用时按容量淘汰最旧条目；内部使用原子状态更新，并发读写安全，快照为不可变列表。

边界与禁止事项：不做自动 UI、网络、设备或崩溃采集，不引入崩溃 SDK、持久队列或离线回放；不提供隐式同意，不能绕过宿主同意直接投递。诊断缓冲只保存白名单 `DuskDiagnostic` 字段，不捕获请求正文、URL、头部或原始异常；它是进程内结构，没有持久化。是否启用必须由宿主以构建常量控制并保持默认关闭。

宿主注入点：宿主实现 `TelemetrySink`、提供同意界面与敏感键值清单，并选择输出端所有权；诊断的启用状态与容量由宿主配置。

## 迁移与候选命名

| 迁移段 | 调整 |
|---|---|
| 旧版到 alpha01 | 状态类型从旧核心归位到 dusk-state；统一 LoadState/DuskFailure，移除 AsyncState/TaskFailure 双模型；取消透传；服务显式创建和关闭 |
| alpha01 到 alpha02 | 显式添加 dusk-network 或 dusk-starter；网络不自动安装；JSON 模型由业务定义，业务信封显式适配；Android=OkHttp、JVM=CIO、浏览器=Js；coroutines 固定 1.11.0 满足 Ktor 3.6.2 的目标元数据 |
| alpha02 到 0.1.0 候选 | 不新增业务领域 API；新增装配覆盖/禁装、网络重试与结果、键值存储、遥测与白名单诊断等基础 API；补接入文档、启动器诊断与资源管理、独立消费者 CI、网络 API 基线和版本/错误码说明；候选仓库继续按当前真实 0.1.0-alpha01 坐标运行 |

0.1.0 试用候选仅承诺受测目标和固定工具链，不能宣传四端稳定、性能更快或包体更小。新内部候选需要独立目录与源码清单；公开版本号、仓库凭据、签名和发布配置留待明确授权。不得覆盖已公开同版本制品；未来发现真实修复才产生 patch 或下一候选，并重新执行相应门禁。未参与实现者五分钟接入与 G08 公共授权不在本轮执行范围。
