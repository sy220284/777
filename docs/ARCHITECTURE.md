# 架构 3.0

> 本文是 777 当前唯一系统架构权威文档。
>
> 架构 3.0 的当前边界是：**模块化单体 + 层级化 Feature 组合 + 共享能力契约 + 极薄进程运行内核**。本文只描述现行架构、系统不变量和持续约束。

## 1. 核心结论

架构优化以所有权、依赖方向、状态事实源和执行边界为准，不以拆更多 Coordinator / Runtime 作为目标。

架构 3.0 固定以下所有权模型：

```text
子功能
  ↓ 注册到
所属 Feature
  ↓ 注册到
LocalFeatureCatalog
  ↓ 由
Application Shell / Feature Host
```

产品 Feature 之间禁止直接依赖内部实现。跨 Feature 协作只能通过共享能力契约或明确的 Feature Port。

共享能力通过中立契约依赖 Platform / Infrastructure。极薄进程运行内核单独负责进程启动、bootstrap / recovery 触发与生命周期协调，不参与每条 Feature 业务调用链，也不解释人物、日记、计划、Todo、GitHub 等具体产品业务。

## 2. 总体架构

```text
┌────────────────────────────────────────────────────────────┐
│                     Application Shell                      │
│ Android / Activity / Compose / Navigation / 生命周期宿主   │
└───────────────────────────┬────────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────────┐
│                    Feature Composition                     │
│                  LocalFeatureCatalog                       │
│                                                            │
│   Shell         Library       Work                         │
│   Automation    Tools         Settings                     │
└───────────────┬───────────────┬───────────────┬────────────┘
                │               │               │
                ▼               ▼               ▼
          Feature 内部子功能聚合与业务状态所有权
                │               │               │
                └───────────────┼───────────────┘
                                ▼
┌────────────────────────────────────────────────────────────┐
│                  Shared Capabilities                       │
│                                                            │
│ Session │ Model │ Agent │ Tool │ Memory │ Resource         │
│ Usage   │ Event │ Runtime │ Persistence │ Diagnostics      │
│                                                            │
│ Session / Run ownership │ resource scheduling │ recovery   │
└───────────────────────────┬────────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────────┐
│                Platform / Infrastructure                   │
│ harness-core / Android runtime / MCP / LSP / device        │
│ persistence / network / third-party integrations           │
└────────────────────────────────────────────────────────────┘
```

进程启动侧单独存在极薄 `LocalRuntimeKernel`：

```text
DshApplication
→ LocalRuntimeKernel
→ LocalRuntimeBootstrapPort
→ 应用组合根
→ Shared Runtime / Feature 初始化与恢复
```

Kernel 只负责进程 start-once、生命周期 scope、bootstrap / recovery 触发与初始化错误投影，不位于每条 Feature 业务调用链中。

## 3. Gradle 模块边界

当前构建基线使用 Kotlin 2.4.20、JVM 21 与 JDK 27+；开发工具链版本与安装方式由 `docs/DEVELOPMENT.md` 维护。构建工具版本变化不改变本文的 Feature / Shared Capability / Kernel 所有权边界。

架构 3.0 不把每个产品 Feature 都拆成 Gradle module。

现有模块继续承担真正的二进制、平台和协议边界：

| 模块 | 职责 |
|---|---|
| `app/` | Android 组合根、产品 Feature、UI、运行内核装配 |
| `core/` | 本机组件仍在复用的 DTO、JSON 编解码与可取消 HTTP 工具；不装配远程会话或中继连接 |
| `harness-core/` | 平台无关 Agent、工具、资源与会话核心契约 |
| `harness-runtime-android/` | Android 进程运行时与持久终端 |
| `harness-interop/` | MCP / LSP / GitHub 等互通能力 |
| `harness-device-android/` | Android 设备能力 |
| `reference-validation/` | 官方语义与差分验证 |

只有当某个能力拥有明显更小且稳定的依赖集合、独立测试/发布价值，并且不会制造循环依赖时，才升级为新的 Gradle module。

## 4. Feature 层

Feature 是产品业务的一级所有权边界。

一个 Feature 必须拥有：

- 自己的业务状态；
- 自己的子功能组合；
- 自己的领域规则；
- 自己的 UI / 路由贡献；
- 自己的持久化适配边界；
- 自己的诊断与测试；
- 对外最小 API 或 Port。

Feature 不得：

- 直接读取另一个 Feature 的 Store / Coordinator / mutable state；
- 把跨 Feature 规则复制到多个入口；
- 绕过所属 Feature 的公开 API / Port，直接穿透到其他领域或共享实现；
- 通过全局 Service Locator 获取任意内部对象；
- 把 UI 页面本身当成业务所有权。

### 4.1 资料库与旧会话归档

[功能目录](../app/src/main/java/com/labteto/dshmobile/local/feature/LocalFeatureCatalog.kt)中的 `LIBRARY` 管理人物图集和日记路由。画像、图库、故事及资料转移仍经各自接口提供。包名或历史类型名中的 `Chat` 不能作为另设一套会话入口、发送器或恢复器的依据。

[归档策略](../app/src/main/java/com/labteto/dshmobile/local/session/LocalSessionArchivePolicy.kt)将旧 `CHAT` 或含 `GROUP` 标记的记录判作只读，即使另一字段为 `WORK`。保留原始数据、摘要与只读搜索展示，不激活、不续跑，也不按成员数量猜测会话类型。

长期记忆的来源失效待办由 Memory 维护，已有 `LocalChatMemoryProjectionPort` 负责派生日记的失效与待办恢复。这个接口处理资料一致性，不发送消息。

用户修正或停用替代日记时，前驱的历史状态与操作一起持久化；替代记录被清理或人物转移后，旧约定仍仅供明确历史查询使用。用户直接修正前驱可将其重新确认为当前内容，普通时间线回滚仍沿原有来源恢复规则执行。


### 4.2 统一会话与任务（WorkFeature）

[会话指令](../app/src/main/java/com/labteto/dshmobile/local/LocalConversationUiPortComposition.kt)只有一条前台运行链。普通发送使用 `send`；用户显式发起工具任务时调用 `sendTask`，团队另有明确指令。[本轮动作](../app/src/main/java/com/labteto/dshmobile/local/agent/LocalForegroundAction.kt)只决定是否具备使用工具的前提，不能从文本、前一轮权限或历史标签推断授权。

目标聚合：

```text
WorkFeature
├─ WorkSend
├─ Plan
├─ Todo
├─ Goal
├─ Approval
├─ Question
├─ RunCenter
├─ BackgroundJob
├─ WorkContext
├─ WorkRecovery
└─ OutputQuality
```

Work 的计划、Todo、目标、审批、问答和运行中心属于同一业务域，由 WorkFeature 统一解释领域语义；共享 Interaction / Jobs 能力只提供中立运行契约和事实。

### 4.3 AutomationFeature

目标聚合：

```text
AutomationFeature
├─ TaskCatalog
├─ Scheduler
├─ WorkAutomation
├─ Webhook
├─ Settlement
└─ Recovery
```

自动化通过 [LocalWorkAutomationExecutionPort](../app/src/main/java/com/labteto/dshmobile/local/work/LocalWorkAutomationExecutionPort.kt) 准备会话并执行任务，不直接调用内部实现。[旧任务](../app/src/main/java/com/labteto/dshmobile/automation/AutomationValues.kt)若带旧目标、人物、静默/时段触发器或互动状态，按只读记录处理，不重绑新会话。

### 4.4 ToolsFeature / SettingsFeature

ToolsFeature 负责工具管理、MCP 集成和用户可见工具入口；运行时真正的 Tool execution contract 属于 Shared Capability。
 
插件技能的安装来源以 `LocalGitHubSkillImporter` 验证过的固定版本收据为准，向 UI 发布 `UiSkillSourceIdentity`（仓库所有者、仓库名、完整提交、目录）；插件列表、详情和批量安装共用来源身份，UI 不再解析 GitHub URL 片段决定归属。账号授权由 `LocalMcpOAuthCoordinator` 暂存回执，`LocalToolsUiFacade` 作为 ToolsFeature 连接变更入口，统一处理 OAuth、手动 Bearer、刷新及失败恢复；已登记服务、工具发现、健康状态、单次工具审批是独立事实，不以工具列表为空作为重新授权理由。

SettingsFeature 负责设置体验和配置入口；真实配置事实仍归对应业务 Owner：Feature 专属配置归所属 Feature，中立跨域配置归对应 Shared Capability。

## 5. 子功能注册与 LocalFeatureCatalog

架构 3.0 将“功能页列表”升级成正式的产品功能组合关系。

规则：

1. 每个子功能路由必须且只能属于一个 Feature。
2. Feature 注册到启动期不可变 `LocalFeatureCatalog`。
3. Catalog 是产品功能组合事实源，不负责具体业务执行。
4. Catalog 在应用运行期间不可动态增删。
5. 新 Feature 可以通过编译期组合加入系统，但不能靠运行时任意 `register/unregister` 改变产品结构。

当前已建立完整的启动期 Feature Catalog：

```text
LocalFeatureCatalog
├─ Shell
│  └─ Home
├─ Library
│  ├─ PersonaGallery
│  └─ Diary
├─ Work
│  └─ Workspace
├─ Automation
│  └─ Tasks
├─ Tools
│  └─ Tools
└─ Settings
   └─ Settings
```

当前 Catalog 已成为七条产品顶层路由的归属事实源；设置二级目的地和抽屉快捷操作由所属 Feature contribution 管理，不等同于独立产品路由；页面内容、Back policy、Drawer entry 与 restore policy 均由各 Feature contribution 持有，Shell 只保留导航宿主执行。

## 6. Shared Capability 层

Shared Capability 是多个 Feature 可以安全复用的纯能力边界。

### Session Capability

`LocalSessionStorageRuntime` 统一持有 Session snapshot Repository / Coordinator，并复用唯一 `LocalSessionEventLogRegistry`；Feature 通过 Session Capability 完成共享会话持久化，不建立独立 Session 所有权。


负责：

- Session 读取、写入与生命周期；
- Session owner / lease；
- 删除与维护事务；
- EventLog / transcript 权威事实；
- 模型请求可重建证据、脱敏 Message / Context / Tool Surface 版本，以及按 requestUid 自动重建和一致性验证；
- ModelHistory Checkpoint 事件水位与尾部重放；
- Session Projection 提供统一注册底座、状态版本与 `asOfSequence` 时间切面；新接入 Projection 由 Feature 持有强类型句柄，Registry 不提供无类型全局状态读取；现有 Feature 投影按 Owner 渐进迁移，不另起第二套事实源；
- Team 的冷投影通过有界批次和可丢弃检查点恢复；Shared Session 只负责检查点文件、日志身份与生命周期，Team Feature 解释并持有领域投影。检查点不是业务事实源；会话身份、状态版本、日志重置或关闭变化后不得复用或回写旧状态，未恢复完成不得发布空团队成功态。
- 后台代理消息的准入与持久化共同遵循 `JobInboxContract`；消息头计入预算，超限在写入队列事实前拒绝，禁止截断已接受正文。历史无法接收消息必须保留原始事实并显式记录拒绝原因。
- Automation 的任务代次由 Store 分配并保留删除后的持久高水位；同 ID 覆盖或重建不得复用旧代次。排程、取消、手动运行、结算和用户反馈均服从被捕获的任务身份。
- 项目目录不可读取时，绑定项目的执行入口必须拒绝执行，不能把缺失规则解释为空规则。技能规则读取与通用文件预览分页分离，按独立字节预算完整读取或明确拒绝；目录元数据读取隔离单个损坏技能。
- 恢复时的所有权裁决。

Work、Automation 都可以依赖 Session Capability，但不得各自建立第二套 Session 所有权。
 
会话历史以 Session EventLog / 原生 Session pager 为唯一持久事实来源；`TranscriptHistoryPager` 统一前台所需对话数量、有界分页、去重和会话切换检查。原生 V6 与 `UiMessageHistoryPort` 分别承担富媒体消息渲染和独立 UI 的字段投影，复用同一分页算法，保留原生消息中的图片、附件和工具执行字段；后续 UI 消息契约扩展须先证明这些字段完整无损，再退出原生展示适配。

### Model Capability

负责：

- profile / account / auth identity；
- provider / protocol / base URL；
- 冻结 route；
- provider adapter；
- streaming / replay；
- 模型能力快照。

一次 Run 启动后模型身份不可因前台设置变化而漂移。

### Agent Capability

负责：

- Agent run identity；
- 主 / 子代理运行契约；
- 子代理启动规格统一声明稳定 `instructions` 与本轮 `task`，并声明 mutation / continuation / history / virtual screen / depth / tool filter / output schema；稳定身份指令随持久子代理恢复元数据保存，运行和恢复前执行同一套能力校验；
- 共享 Prompt 分层编排只负责稳定/动态层的确定性顺序、预算与缓存指纹，不解释 Library / Work / Project 等 Feature 的业务语义；Prompt 也不作为权限、安全或副作用边界；
- Structured Result 使用专用的有界 `JsonSchemaValidator` 处理子代理结果；模型收到 JSON-only 结果约束，终态先校验再提交。工具输入则统一通过 Tool Registry 的完整标准 JSON Schema 引擎（含原生、MCP 与 Work 草稿入口）；
- 前台与持久子代理共享 `QueuedAgentInput` 消息契约；Inbox 有界且满载显式拒绝，禁止通过淘汰旧消息伪装成功；
- checkpoint；
- continuation；
- 持久 Child Agent 的稳定身份、durable inbox、history checkpoint 与 cold resume；一次 Activation 结束后显式 continuable Agent 进入 `dormant`，仅在新消息到达后重新激活，恢复保持全局 Step / 动态预算与终态结算语义；
- run recovery；
- tool result continuation 语义。

### Tool Capability

负责：

- 工具注册；
- capability exposure；
- approval boundary；
- tool execution；
- structured result；
- side-effect 语义；
- 工具活动只从 Session EventLog 中现有的 `tool/call`、`tool/execution-started`、`tool/result` 派生只读 Projection；Activity 不建立第二条持久事实流。

产品 ToolsFeature 与 Tool Capability 必须区分：前者是产品功能，后者是运行能力。

### Memory / Resource / Usage / Event

这些能力继续保持单一事实源，并允许多个 Feature 复用；任何 Feature 不得为了局部方便复制第二套账本、调度器或事件源。

## 7. LocalRuntimeKernel

`LocalRuntimeKernel` 是架构 3.0 的极薄进程生命周期内核，不承担领域业务和共享运行事实的所有权。

当前职责只有：

- 进程 start-once；
- 进程级 CoroutineScope / 生命周期；
- 调用中立 `LocalRuntimeBootstrapPort`；
- 触发 bootstrap / startup recovery；
- 初始化与后台 Runtime 失败投影。

Session ownership、Agent run identity、迟到提交栅栏、资源调度、共享持久化与 recovery coordination 属于 Shared Runtime / Shared Capability，由对应单一 Owner 持有。

具体 Feature / Provider 的构造和装配位于应用组合根。

Kernel 不理解：

- 人物、图集、日记和旧会话载荷；
- Work 计划 / Todo / Goal；
- Model Provider 业务；
- GitHub Token / Tool 领域配置；
- Settings 页面或其他具体 UI；
- Feature 专属状态与规则。

## 8. 状态模型

现有 `LocalHarnessState` 仅保留为 Runtime-owned 的兼容聚合与只读投影容器；领域状态已经拆分，Feature 不得持有完整聚合可写入口：

```text
KernelState
├─ lifecycle
├─ owner
└─ resources

Library（独立资料投影）
├─ PersonaGallery
└─ Diary

WorkState
├─ plan
├─ todo
├─ goal
├─ approval
├─ question
└─ jobs

ModelState
└─ route / profiles / configuration
```

UI 通过会话、队列、资料库和外壳的窄接口读取状态；高频流式输出独立更新，不写回全局聚合对象。

## 9. UI 与导航

UI 只依赖 Feature API / projection，不依赖 Store、Coordinator 或 Kernel 内部实现。
 
Tools 页面通过 `ToolsManagementUiPort` 读取经身份校验的技能来源、连接及可用状态，`LocalToolsUiFacade` 负责实现与装配。会话历史使用分页投影；旧档案的检索和显示都使用只读文本，媒体与未知类型按名称或类型呈现，不触发旧附件或工具执行。


目标导航链：

```text
Compose Shell
  ↓
LocalFeatureCatalog
  ↓
Feature route contribution
  ↓
Feature UI
```

路由归属和页面状态枚举由 `LocalFeatureCatalog` 统一提供，架构门禁持续验证唯一归属。

各 Feature 自己贡献页面渲染、Back ownership、Drawer 入口和恢复策略，Shell 只按 `LocalFeatureCatalog` 与 contribution 契约执行导航。

#766 恢复 V6.3 原生界面后，生产 `AppRoot` 通过 `LocalHarnessScreen` 与 `LocalFeatureCatalog` 的 Feature contributions 装配页面。朝夕 UI 及 UI 3.0 可插拔 Host 已退役；系统架构 3.0 的业务所有权、共享 Session 和副作用约束继续生效。原 UI 3.0 实施台账仅供历史迁移参考，不可当作现行生产装配或验收结论。

## 10. Product Feature 与 Runtime Plugin 的区别

两种扩展机制禁止混为一套：

| 机制 | 适用对象 | 生命周期 |
|---|---|---|
| Feature Catalog | Library / Work / Automation / Tools 等产品功能 | 启动期组合，运行时不可变 |
| PluginCatalog / PluginManager / PluginRegistry | MCP、设备、运行时 provider、可替换工具插件 | 支持受控运行时启停/替换 |

产品 Feature 不采用任意热卸载，避免 Session 正在运行时业务解释器突然消失。

## 11. 单向依赖规则

业务调用依赖：

```text
UI
↓
presentation / Feature API / projection
↓
Feature internal
↓
Shared Capability / Shared Runtime contract（按需）
↓
Platform / Infrastructure
```

进程启动依赖：

```text
DshApplication
↓
LocalRuntimeKernel
↓
LocalRuntimeBootstrapPort
↓
应用组合根
```

边界要求：

- Shared Capability 不依赖 Feature internal；
- Feature internal 不依赖 sibling Feature internal；
- Automation 通过 `LocalWorkAutomationExecutionPort` 调用任务能力；
- UI 不直接依赖领域 Store / Coordinator / Runtime；
- Kernel 不依赖 Feature internal，也不承载 Feature / Provider 构造；
- 跨 Feature 调用必须通过稳定 Port，且 Port 归属于提供能力的一侧。

## 12. 当前运行边界核对

架构 3.0 的当前实现必须持续满足以下边界。

### 12.1 Feature 领域所有权

- Library 提供人物图集与日记入口；旧会话归档仅作兼容读取。
- WorkFeature 拥有计划、Todo、Goal、Work 上下文、Work 恢复语义、运行中心领域投影与 Work 专属规则。
- AutomationFeature 拥有任务目录、调度、计划、Webhook、结算和 Automation 领域状态。
- ToolsFeature 拥有用户可见工具管理与 MCP 设置体验；实际 Tool execution contract 属于 Shared Tool Capability。
- SettingsFeature 只负责设置体验和配置入口，真实配置事实归对应 Feature 或 Shared Capability。

Feature 不持有 sibling Feature internal，不复制其他领域规则，不接收完整可写聚合状态。

### 12.2 Shared Runtime / Shared Capability

共享运行层负责跨 Feature 的中立事实与运行能力：

- Session ownership / lease；
- Agent run identity 与迟到提交栅栏；
- resource scheduling / lease；
- recovery coordination；
- Session snapshot / EventLog / transcript 权威事实；
- Model route/profile 与 credential 边界；
- Tool execution / approval / structured result；
- 模型声明 `tool/call` 与真实 admission `tool/execution-started` 分离，真实执行拥有稳定 execution identity；
- Memory / Usage / Diagnostics 等中立能力。

每项共享事实只有一个 Owner，Feature 通过稳定契约消费，不建立第二套账本、调度器、Session owner 或恢复状态。

### 12.3 应用组合根与 Runtime Kernel

应用组合根负责：

- Feature / Provider 构造；
- Hilt binding 与跨边界 Adapter；
- `LocalRuntimeBootstrapPort` 实现；
- Shared Runtime 与 Feature 的启动装配；
- 平台 Provider / Plugin composition。

`LocalRuntimeKernel` 只负责：

- process start-once；
- 生命周期 CoroutineScope；
- 调用 `LocalRuntimeBootstrapPort`；
- bootstrap / startup recovery 触发；
- 初始化与 Runtime 后台失败投影。

Kernel 不承担具体产品 Feature、Model Provider、Tool 领域、Settings 或 UI 业务。

### 12.4 状态与投影

- `LocalHarnessState` 只作为 Runtime-owned 兼容聚合与只读投影容器。
- Library / Work / Model / Runtime 等领域状态由各自 Owner 维护。
- UI 只消费窄 presentation / Feature API / projection。
- 高频 streaming preview 独立于低频 Shell / 页面聚合状态。
- 配置、EventLog、Session snapshot、Jobs、Usage 等事实都必须保持单写。

### 12.5 FeatureCatalog 与 UI contribution

- `LocalFeatureCatalog` 是启动期产品路由归属事实源。
- 每个 route 只属于一个 Feature。
- 页面内容、Back policy、Drawer entry、restore policy 由对应 Feature contribution 持有。
- Shell 只负责导航栈、抽屉和系统 Back 等宿主执行。
- Product Feature Catalog 与 Runtime Plugin lifecycle 分离。

## 13. 架构变更约束

任何新增功能、重构或所有权调整都必须按当前边界完成闭环：

```text
确定 Feature / Shared Owner
→ 定义公开 Port / API
→ 明确状态与配置事实源
→ 在应用组合根完成生产装配
→ 接入 FeatureCatalog / UI projection（如适用）
→ 验证 Session / Run / Recovery / 持久化语义
→ 架构门禁与完整 CI
```

要求：

- 同一领域事实只有一个可写 Owner。
- 同一生产能力只有一套有效 DI / Registry / Worker / serializer / route 装配。
- Shared Capability 保持中立，不能吸收 Feature 专属业务规则。
- Kernel 不扩大为产品业务容器。
- UI 不直接依赖领域 Store / Coordinator / Runtime。
- 跨 Feature 调用通过提供方拥有的稳定 Port。
- 兼容数据只在明确 normalize / migration 边界处理，正常运行主链只使用当前模型。
- 任何当前架构债务必须精确记录消费文件、依赖边、退出条件和验证方式。

## 14. 当前必须保留的系统不变量

当前实现必须持续保持以下核心行为：

- `LocalSessionRuntimeRegistry` 的 Session owner 单一所有权；
- Automation `scheduleGeneration` 的提交权；
- `LocalAgentRunCoordinator` 的迟到结果栅栏；
- 模型请求冻结配置和路由身份；在请求配置冻结时应用温度上限，等待和重试不应再读取实时上限；
- Tool side-effect 不明时禁止盲目重放；
- EventLog 继续作为持久事实流，模型历史缓存 / Checkpoint 只能作为带水位的派生物；
- 每次模型请求必须留下可校验的 request evidence；工具与模型可见 Context Surface 变化必须可追踪；
- 活动会话与只读归档隔离，普通回复不继承工具任务权限；
- streaming preview 独立；
- Token ledger 单一账本；
- Plugin lifecycle 继续由 PluginManager 管理。

## 15. 架构实现参考

Feature、Shared Capability 和 Runtime Kernel 继续保持既定所有权、依赖方向与唯一事实源。静态脚本用于定位结构问题。

## 16. 调试方式

发现架构问题后以实际调用链定位、修正并按需测试。


## 17. 相关权威文档

- 系统联审规范：[`SYSTEM-AUDIT-GUIDE.zh-CN.md`](SYSTEM-AUDIT-GUIDE.zh-CN.md)
- 共享审计结论：[`SHARED-AUDIT-CONCLUSIONS.zh-CN.md`](SHARED-AUDIT-CONCLUSIONS.zh-CN.md)
- 验证规范：[`VALIDATION.md`](VALIDATION.md)
- Android Harness 当前状态：[`ANDROID-HARNESS-STATUS.zh-CN.md`](ANDROID-HARNESS-STATUS.zh-CN.md)
- 系统执行规则：[`../AGENTS.md`](../AGENTS.md)
- 系统联审：[`SYSTEM-AUDIT-GUIDE.zh-CN.md`](SYSTEM-AUDIT-GUIDE.zh-CN.md)
- 验证规则：[`VALIDATION.md`](VALIDATION.md)
- 安全边界：[`SECURITY.md`](SECURITY.md)
- UI / UX：[`UI-UX.zh-CN.md`](UI-UX.zh-CN.md)
- 本机 Harness 当前状态：[`ANDROID-HARNESS-STATUS.zh-CN.md`](ANDROID-HARNESS-STATUS.zh-CN.md)

### 2026-10-09 审计机制收口

存储层由 `RecoveringDocumentFile` 保留待恢复状态，`DurableFileCommit` 定义可靠提交顺序，`JournalDocumentFile` 维护有界 WAL 与缓存；领域继续拥有变更编解码和归约。上下文放置与压缩机制共享，会话摘要内容和完整技能规则由 Feature 解释。团队使用独立事件 codec 与纯 reducer；命令副作用仍只有 `LocalAgentTeamRuntime` 所有者。Work 智能体操作、后台执行及邮箱恢复从组合根移入对应服务。运行中心完整历史使用已有 EventLog 游标，无新增持久事实库。


## 18. 统一智能体运行、客户端契约与高级功能入口（PR #924）

本机 Harness 是执行服务；Compose 是消费端。采用与 Codex App Server 的 Thread / Turn / Item 对应的 Session / Work Run / EventLog 语义；这是一组本地公开 Feature Port，不另建 socket 服务、任务账本或后台代理进程。

- **唯一执行**：普通前台子智能体、普通持久子智能体、Fork 与 Team 成员复用 `LocalSubagentRunner` / `LocalPersistentJobRecoveryCoordinator`。持久子智能体与团队成员从 `LocalAgentSpawnController.startPersistent` 接收同一请求契约；Team 仅提供成员身份、任务板、消息路由和成员准入要求。
- **唯一 Agent 控制**：`LocalWorkAgentControlRuntime` 由 Work Composition 创建一次。模型工具经 `LocalAgentControlPlane` 调用，UI 经 `LocalWorkAgentController` 调用，复用同一个 `LocalAgentControlPort`。原始 Job ID、Session owner、成员关联及 checkpoint 是真实身份；UI 仅持有快照和操作回执。
- **唯一 UI 契约**：`WorkAgentUiPort` 发布 `UiWorkTeamSnapshot`（含 Team 与独立 Child 列表），`WorkTeamUiCommand` 是同一组类型化控制命令。旧 `WorkTeamUiPort` 仅为编译时别名，未保留第二实现。现行 V6 页面只经 `LocalWorkFeatureUiActions.agentAction` 调用该契约；Team 独有的成员和任务规则仍由 Team Owner 处理。
- **统一展示**：会话的“智能体协作”入口由 `LocalAgentTeamUiState.withJobs` 从现有 Job 列表投影普通子智能体，Team 成员由 Team EventLog 派生。没有新增可写 UI 事实库。单独子智能体可查看、发消息、暂停、继续、关闭；Team 保留任务板与消息处理。
- **完整恢复与结果**：子任务 history checkpoint v3 完整保存已选工具和最终结果，读取继续支持 v1/v2。Job 输出是有界状态摘要；团队、独立助手与 Agent 的 `job_output` 在校验原 Job 所有权后，通过同一无状态结果投影读取 Session 原检查点。活跃轮次显示当前进度，终态缺少结果事实时明确报错。
- **高级功能按需**：日常 Work 使用单 Agent，要求独立调查时使用 Subagent，确需多成员及任务依赖时使用 Team；不让普通任务为没有运行的团队持续占用模型工具表。MCP、技能、LSP、Android 设备仍通过原 `ToolRegistry` 发现与审批，不通过 UI 获得额外权限。

验收优先级：P0 持久 Job 共用启动、身份/权限/取消与恢复；P1 Work/UI Agent 契约、设备与工具曝光；P2 旧接口和展示适配清理。以本 PR 最新 HEAD 的 JVM、Android 编译/设备、插件、SQLite 和架构门禁为实际完成依据。
