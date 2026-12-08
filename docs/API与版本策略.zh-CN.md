# 0.1.0 候选公开接口、错误码与迁移审查

审查日期为 2026-12-07。当前仓库制品版本保持 0.1.0-alpha01；alpha02 和 0.1.0 是内部工作包阶段，未公开发布。没有额外公共兼容包袱，仍需保存可审查的接口差异与迁移说明；候选通过不自动授权标签、提交、推送或公共仓库发布。

## 公开面与基线

| 模块 | 公开职责 | 基线与本次差异 |
|---|---|---|
| dusk-core | Dusk/create、类型化插件/服务键、生命周期与所有权、环境/时间/调度器、安全失败与诊断模型 | Android/JVM/多平台三份既有基线；无接口签名变化，配置失败补回 pluginName 以定位模块 |
| dusk-state | StateStore、Reducer、StoreUpdate、CoroutineTask、LoadState | Android/JVM/多平台三份既有基线；本轮不增加或修改库接口 |
| dusk-logging | 显式 Logging、配置、输出端、级别与已脱敏事件 | Android/JVM/多平台三份既有基线；本轮不增加或修改库接口 |
| dusk-network | 显式 Network、配置、DuskNetwork、完整 DTO/显式适配、平台 HttpClient 工厂与 NetworkException | alpha02 源码已存在，但仓库缺少已跟踪 API 基线；本轮由受测源码生成 Android/JVM/多平台基线并执行 checkKotlinAbi |
| dusk-starter | 精确 API 聚合 core/state/logging/network | 没有独立运行时与服务门面，以真实依赖图和候选元数据门禁代替非空接口文件 |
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

## 迁移与候选命名

| 迁移段 | 调整 |
|---|---|
| 旧版到 alpha01 | 状态类型从旧核心归位到 dusk-state；统一 LoadState/DuskFailure，移除 AsyncState/TaskFailure 双模型；取消透传；服务显式创建和关闭 |
| alpha01 到 alpha02 | 显式添加 dusk-network 或 dusk-starter；网络不自动安装；JSON 模型由业务定义，业务信封显式适配；Android=OkHttp、JVM=CIO、浏览器=Js；coroutines 固定 1.11.0 满足 Ktor 3.6.2 的目标元数据 |
| alpha02 到 0.1.0 候选 | 无新增业务 API；补接入文档、启动器诊断与资源管理、独立消费者 CI、网络 API 基线和版本/错误码说明；候选仓库继续按当前真实 0.1.0-alpha01 坐标运行 |

0.1.0 试用候选仅承诺受测目标和固定工具链，不能宣传四端稳定、性能更快或包体更小。新内部候选需要独立目录与源码清单；公开版本号、仓库凭据、签名和发布配置留待明确授权。不得覆盖已公开同版本制品；未来发现真实修复才产生 patch 或下一候选，并重新执行相应门禁。未参与实现者五分钟接入与 G08 公共授权不在本轮执行范围。
