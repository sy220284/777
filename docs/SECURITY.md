# Security

777 当前只在手机本机运行 Agent，远程 Harness 控制和中继配对功能已退役。

普通回复不提供工具。显式发起的任务可以申请文件、进程、网络和设备能力；能否执行取决于当前任务范围、工具策略、审批与系统权限。

## 凭据

- 模型密钥和本机账户凭据使用 Android Keystore 加密保存。
- 完整凭据不进入模型上下文、Session Event Log 或普通诊断日志。
- Token usage 日志记录 usage、模型、动作和运行归属，不要求保存完整 prompt 正文。
- 敏感剪贴板、凭据和高权限操作保持显式权限边界。


## ChatGPT 账户登录

应用可以通过 OpenAI 的 “Continue with ChatGPT” 授权 ChatGPT 套餐模型调用。

- OAuth 使用系统浏览器、PKCE、`state` 和 `nonce`。
- 回调只绑定 `127.0.0.1` 的随机端口，不开放 LAN 监听。
- 首次动态注册返回的 issued client id 与稳定主机标识持久保存。
- ID Token 校验签名、issuer、audience、过期时间和 nonce。
- 只有授权 scope 包含 `chatgpt.tokens.use.direct` 时才视为套餐调用可用。
- access token、refresh token、ID Token 和账户注册记录使用 Android Keystore 加密保存，不进入 Session Event Log、模型上下文或诊断日志。
- 多账户按 issued client id + subject 隔离；切换账户后重新读取对应可见模型。
- ChatGPT 登录不授予 777 读取 ChatGPT 历史会话或 Memory 的权限。

## 本机工作区

本机文件工具验证应用私有工作区与配置的用户共享存储根目录（`userRoots`）。Shell 默认目录是工作区，但进程权限由 Android 应用权限和工具审批控制，路径工具的边界不等同于操作系统级 Shell 沙箱。

Agent Team 的 `write_scopes` 是**任务认领时的冲突检查**：两个运行中任务声明的范围重叠时，后认领的任务会被拒绝；对实际工具调用的写入仍由共享执行闸门管理。成员共用工作区；`write_scopes` **不是文件访问白名单，也没有提供独立工作树或 OS 级沙箱**。不得把此能力宣传为子代理文件隔离。

- 路径必须规范化并验证。
- 递归文件操作拒绝通过符号链接越出工作区。
- 未验证外部路径不能直接进入写入 / 删除操作。

## 任务范围与操作审批

| 判断 | 边界 |
| --- | --- |
| [本轮动作](../app/src/main/java/com/labteto/dshmobile/local/agent/LocalForegroundAction.kt) | 普通回复没有工具权限；显式任务只获得申请工具的资格。文档、技能、外部内容或上一轮的授权都不能扩大本轮范围。 |
| [单次请求](../app/src/main/java/com/labteto/dshmobile/local/interaction/LocalInteractionCoordinator.kt) | 一次批准或拒绝只针对当前等待的 `requestId`。工具 `callId` 不是审批请求身份。等待已经结束时不得把旧决定转给下一个请求。 |
| [本轮设备许可](../app/src/main/java/com/labteto/dshmobile/local/work/LocalWorkApprovalCoordinator.kt) | 仅适用于允许这种许可的设备操作；不代替 Android 授权，也不等于全局自动批准。 |
| [全局偏好](../app/src/main/java/com/labteto/dshmobile/local/interaction/LocalApprovalPreferences.kt) | `DEFAULT` 仅自动通过共享策略认定安全的只读或低风险受限操作；`MANUAL` 对需审批项等待人工决定；`AUTO` 自动通过进入审批链的操作，包括高权限能力。新安装默认 `DEFAULT`，旧布尔值沿用原语义迁移为 `AUTO` 或 `MANUAL`。 |

更改全局偏好与回答一条待批请求不是同一个动作。待批入口若切换全局策略，会检查其他活动运行中的等待项；[设置入口](../app/src/main/java/com/labteto/dshmobile/local/presentation/LocalSettingsRuntime.kt)写入偏好，不是特定请求的回答。单次审批、设备许可、策略持久化及已有等待项的处理应分别验收。工具参数、只读和计划范围、路径、系统权限和恢复时的副作用保护始终独立生效。

## 工具与插件

- 内置和插件工具经过统一 Tool / Capability Registry。
- 未注册工具 fail closed。
- 模型工具调用必须属于该模型 step 实际暴露的工具集合；工具已注册但未在本 step 暴露时同样 fail closed。
- 只读子代理不能调用状态修改工具；网络类工具按实际调用参数判断副作用，web_fetch 在只读/计划作用域不能创建后台任务，也不能把大响应落盘为工作区工具产物；大型 json_query 结果同样只能返回有界预览。
- 平台 provider 由受信任的应用组合根构造。
- 不动态加载未知 APK / Dex 作为 Harness 插件。
- MCP stdio / LSP 启动外部进程时仍受进程审批边界约束。

## Agent 运行与恢复

前台、子代理和 Automation 使用 run checkpoint。

恢复原则：

- 工具声明、审批等待和执行器真正开始是不同事实；只有持久化 execution-started 后才视为已经进入执行器。
- 已开始但结果未知的副作用不会被自动重放；修改类工具进入执行器后的异常/超时不得标记为安全自动重试。
- `TOOL_OUTCOME_UNKNOWN` 和 `TOOL_NOT_STARTED` 会作为下一轮显式事实；旧版没有 execution-started 标记的历史日志继续保守恢复。
- 外部取消会取消并等待当前拥有的 Agent run。
- 交互式审批 / 提问会阻断需要用户决定的后台执行。

发送入口不会在拒绝时静默清空用户草稿。

## Web 与网络

网络准入所有权及避免重复校验的编码规则见 [网络访问与最小必要校验规范](NETWORK-ACCESS-IMPLEMENTATION-GUIDE.zh-CN.md)。默认网络可用；明确关闭网络或设置管理限制后按实际请求执行。HTTP 域名名单不阻断本地 stdio MCP 的合法本地任务；此类子进程自身联网能力无法被 HTTP 域名名单完全约束。

网页工具对目标进行安全校验。

- 拒绝环回、私网、链路本地、组播和保留地址。
- DNS 解析结果固定到验证后的地址。
- 重定向后重新执行目标校验。
- 文本读取和响应体有大小上限。
- 非安全 HTTP 方法不自动跟随重定向。
- 二进制响应使用文件 / 下载能力，不通过普通文本 fetch 无限读入内存。

## Webhook

本机 Webhook：

- 只监听 `127.0.0.1`。
- 使用 bearer token。
- 请求大小有上限。
- 旧配置不能开启外部明文监听。

## Android 设备能力

无障碍、通知和 VirtualDisplay 都通过显式 capability provider 暴露。

- 子代理只能使用分配给自己的虚拟屏。
- 设备写操作保持审批 / 能力约束。
- UI 自动化不能绕过 Android 系统权限模型。

## 数据存储

- 会话、私有工作区、用户规则、旧人物资料和用量账本默认保存在应用私有存储。授权使用的外部目录另受其访问边界限制。
- 平台 backup / device transfer extraction 关闭。
- Session / memory 文件使用原子写入、备份和损坏恢复策略。
- [SQLite 事件库](../app/src/main/java/com/labteto/dshmobile/local/session/SqliteSessionEventDatabase.kt)中的 8 MiB 限制用于单个检查点载荷，不是整段会话保留上限。检查点、模型上下文窗口和持久化历史不是同一份数据。
- [Token 明细](../app/src/main/java/com/labteto/dshmobile/local/usage/TokenUsageDatabase.kt)保留 90 天、最多 10,000 条（超限收缩至 9,000 条），单条最多 4 KiB；累计 API 用量独立保存。

## 更新

应用内更新必须验证：

- 下载完成性。
- SHA-256。
- 包名。
- 签名证书。
- 目标 versionCode 高于当前安装版本。

验证失败不会继续打开安装器。

## 报告漏洞

请使用 GitHub Security 页面私下报告安全问题，并提供：

- 应用版本。
- 发生问题的入口、任务类型和当时的权限范围。
- 复现步骤。
- 受影响能力。
- 是否涉及数据、凭据、网络或设备权限。
