# 多模态能力矩阵与统一创作业务契约

先看[当前型号与协议](MODEL-PROTOCOL-REPLY-DEFAULTS-20261020.zh-CN.md)能否理解输入，再看[媒体目录](../app/src/main/java/com/labteto/dshmobile/local/model/LocalMediaCatalog.kt)有哪些创作服务。能看图不等于能生图，能生成视频也不等于当前会话能直接分析视频。

## 概念边界

- **理解能力**：按型号、官方地址和协议判断。当前可编码的视频输入有两类：[MiniMax M3 系](MINIMAX-ADAPTATION.zh-CN.md)的 Anthropic Messages 和 [Kimi Code 指定型号](KIMI-CODE-ADAPTATION.zh-CN.md)的 Chat Completions。无对应能力时应明确说明，不把抽帧、转写或只看文件名当成已经理解完整视频。
- **语音转写**：用户选择的独立创作操作，由 [submitTranscribe](../app/src/main/java/com/labteto/dshmobile/local/presentation/LocalMediaCreationRuntime.kt) 按所选服务处理，不是所有附件的固定前置步骤。
- **创作能力**：独立产品 API 的文生图、视频任务、TTS、ASR。它有自己的创作模型 ID、URL、请求与结果格式、计费规则；跟当前聊天模型分开。选中已配置的官方模型账户，仅借用该账户关联的 API 凭据；不把聊天模型 ID 错送到生成端点。
- **文档已支持**：官方提供能力，但 777 尚无经过协议验证的适配器。此状态**不能**在手机 UI 宣称“可创作”，也不能把预置模型标成生成能力。
- **已接通**：官方专属适配器、结果处理和用户入口都已编码。并不等同真实付费帐号在线验证通过。
- **套餐权限**：聊天/编码套餐与官方独立生成 API 产品不等价；ChatGPT 套餐 OAuth 凭据不用于 OpenAI 图片/TTS/ASR；MiniMax 编码套餐是否能用生成 API 由服务商判定，不假设免费。

## 客户端已接入的创作目录

| 账户路由 | 创作服务 | 输入或权限限制 |
| --- | --- | --- |
| MiniMax | 图片 `image-01`、视频 `MiniMax-Hailuo-2.3`、配音 `speech-2.8-hd`、转写 `asr-1.0` | 官方 M3 系 Messages 路由可直接分析 1 个视频，原文件上限 44,000,000 字节；生成和分析是两条路径。 |
| OpenAI | 图片 `gpt-image-2.5-flare` / `gpt-image-2.5-sunburst`、配音 `gpt-4o-mini-tts`、转写 `gpt-transcribe` / `gpt-4o-transcribe` | 官方 API Key，不接受 ChatGPT 套餐 OAuth。 |
| 阿里云 Qwen | 图片 `qwen-image-3.0` / `qwen-image-3.0-pro`，视频 `wan2.6-t2v` | 图片需要匹配 Model Studio 工作空间地址；不能由旧 DashScope 地址推断。 |
| Google Gemini | 图片 `gemini-3.1-flash-image` / `gemini-2.5-flash-image` | 当前目录没有 Gemini 视频或音乐生成项。 |

DeepSeek、Kimi Code、Claude、GLM 及自定义兼容代理不因具备某种输入能力而获得以上创作入口。Kimi Code 默认 Responses 不发送视频；可用的 Chat Completions 路由每次最多 1 个视频、上限 20 MiB。

## Responses 生图与独立图片服务

普通回复不提供工具。历史 PR #727 曾描述套餐在对话里直接调用 `image_generation`；当前[原生工具判定](../app/src/main/java/com/labteto/dshmobile/local/model/LocalNativeModelTools.kt)和[请求编码](../app/src/main/java/com/labteto/dshmobile/local/model/OpenAiResponsesClient.kt)都排除套餐授权。适配器保留相关字段不等于用户有该入口，[请求选项](../app/src/main/java/com/labteto/dshmobile/local/LocalModelRequestOptions.kt)默认关闭。

要生成图片，按实际可用的媒体账户选择创作服务。显式工具任务使用 `media_image_options` 查询、按指定 `offer_id` 和工具审批提交，再用原任务 ID 查询；不要擅自改用其他付费账户。

## 统一业务流及状态事实

会话中的媒体创作入口 → `LocalMediaCatalog.offers()` → 选择操作、创作模型与账户 → `LocalMediaCreationRuntime` → 记录任务所属的 `sessionId` 和结果 → 在对应会话中预览、播放或分享。

1. 业务操作只有 `IMAGE` / `VIDEO` / `SPEECH` / `TRANSCRIBE` 四种；每种能力只显示已接入可执行模型，不复制服务商专用面板；列表按照用户已配置凭据来源生成。对应底层选择精确到 profile ID + 服务商 + 操作 + 创作模型 ID。
2. 执行时冻结选项并复用 `LocalModelCredentialResolver.resolve(..., profile)`，不再次读取聊天的 mutable active model。服务商 SDK 只能处理自己的协议与生成结果，不能控制 UI 的模型选择。
3. 图片优先将官方返回的 HTTPS 结果下载到应用持久目录并在聊天内预览；下载失败才保留带警示的临时链接。配音以 MP3 直接在聊天中播放并分享；ASR 文字持久记录到所属聊天并可引用/复制；视频以单张卡片呈现提交、排队、生成、完成状态，在页面可见时只读自动查询（不重复生成），完成后异步尝试保存 MP4，支持原位播放与分享。
4. 当前视频接入 MiniMax Hailuo 2.3 和 Qwen Wan 2.6；它们采用不同的提交／查询端点，并保留持久视频任务档案；不冒充 Gemini Veo、其他 Wan 型号等未适配的异步任务已支持。已开始生成的外部收费任务不会因页面离开自动退款，也不静默创建新任务重试。
5. 费用与用量采用服务商各自的账号事实源，不把 MiniMax 套餐余额跨服务商共享。UI 明确提示各创作产品可能单独计费。
6. 账户配置只决定候选入口。是否获准、实际价格和服务状态由服务商决定；失败应显示原因，不自动换账户或重复扣费。
7. 旧 `MiniMaxMediaSheet`／`MiniMaxMediaViewModel`／`LocalMiniMaxMediaRuntime` 退出，原 `MiniMaxNativeMediaClient` 仅保留作为 MiniMax provider transport，避免复制业务状态。

## 官方证据源

- MiniMax：https://github.com/MiniMax-AI/cli/blob/main/src/client/endpoints.ts 、https://github.com/MiniMax-AI/cli/blob/main/src/types/api.ts 、https://github.com/MiniMax-AI/cli/blob/main/skill/SKILL.md
- OpenAI GPT Image 官方端点与模型：https://developers.openai.com/api/reference/resources/images/methods/generate （`/v1/images/generations`；新 GPT Image 输出 `b64_json`）；https://developers.openai.com/api/docs/deprecations （旧版 GPT Image 正在退役）
- OpenAI TTS：https://developers.openai.com/api/reference/resources/audio/subresources/speech/methods/create （`gpt-4o-mini-tts`、`/v1/audio/speech`）
- OpenAI STT：https://developers.openai.com/api/reference/resources/audio/subresources/transcriptions/methods/create （`gpt-transcribe`、`gpt-4o-transcribe`、`/v1/audio/transcriptions`）
- Qwen Image 官方 OpenAI 兼容 API：https://help.aliyun.com/zh/model-studio/qwen-image-generation-and-editing-api-reference （`/compatible-mode/v1/images/generations`，返回 URL，非通用 GPT Image Base64）
- 阿里云万相专业视频模型：https://help.aliyun.com/zh/model-studio/use-video-generation/ ；Wan 异步生成与 24 小时任务／URL 有效期：https://help.aliyun.com/zh/model-studio/text-to-video-guide （已接通 Wan 2.6，其他型号不能据此冒充已适配）
- Gemini 图片生成/REST：https://ai.google.dev/gemini-api/docs/generate-content/image-generation ，模型：https://ai.google.dev/gemini-api/docs/models
- Gemini Veo：https://ai.google.dev/gemini-api/docs/veo （异步视频，不应复用 MiniMax 任务轮询路径）
- DeepSeek Flash Vision：https://api-docs.deepseek.com/guides/vision/
- Claude Vision：https://docs.anthropic.com/zh-CN/docs/build-with-claude/vision
- Kimi 官方 API：https://www.kimi.com/help/kimi-api/api-overview 、https://www.kimi.com/help/kimi-api/api-model-capabilities 、https://www.kimi.com/help/kimi-api/api-troubleshooting （尤其关注 Kimi Code 与开放平台账户隔离）

## 验证说明

代码层含 `LocalMediaCatalogTest`：只有官方 HTTPS 账户与 API Key 才进入创作候选；验证套餐 OAuth 排除、不同凭据来源独立、模型 ID 精确校验、纯文本聊天模型仍可借同一账户调用独立创作产品、代理不可冒用官方创造力。

媒体服务实际可用范围取决于用户配置的账户、权限和供应商接口。


## 源码复审补充（同日）

1. Qwen Image 3.0 兼容端点在当前官方文档中明确要求百炼 Workspace 域名（`{WorkspaceId}.{region}.maas.aliyuncs.com/compatible-mode/v1`）。不再对旧 `dashscope.aliyuncs.com` 聊天路由直接宣称 3.0 文生图已接通；该旧官方入口仍可通过独立 DashScope 异步协议提供已适配的 Wan 2.6 文生视频。API 权限和模型实际开通范围仍以账户响应为准。
2. Qwen Image 3.0 OpenAI 兼容接口仅对 `qwen-image-3.0`/`qwen-image-3.0-pro` 开放；旧 `qwen-image-plus` 未沿用该协议。参见 2026-10-10 官方说明：https://help.aliyun.com/zh/model-studio/qwen-image-generation-and-editing-api-reference 。
3. 新媒体请求复用 Android 可取消的 OkHttp 调用，但不再继承共享短请求 30 秒读取超时。媒体服务 HTTP 200 但返回 `error`/`code` 时标记失败；Gemini Base64 图像依据实际 `inlineData.mimeType` 保存和分享。
4. OpenAI 音频上传优先根据 Android SAF 提供的原始文件名识别合法扩展名，在原始 MIME 缺失时仍允许已明确支持的格式，拒绝将其他音频伪装为 MP3。文档：https://developers.openai.com/api/reference/resources/audio/subresources/transcriptions/methods/create 。
5. 同一视频创作模型可以连续提交多个任务，`LocalMediaStore` 统一持久保存任务身份、原账户路由指纹、服务商任务 ID、终态与错误。面板退出后进程内媒体运行时仍继续提交。进程崩溃恰在远端接受付费请求但尚未拿到任务编号的极端窗口，记录会恢复为 `OUTCOME_UNKNOWN`，不自动重试；只有用户向服务商核对才可确定远端是否接收。这一风险无法仅靠本机存储完全消除。

## 请求和结果约束

- 根据阿里云 2026-10-10 更新的 **Qwen-Image 3.0 OpenAI 兼容图片接口**，客户端目录只声明该接口明确支持的 `qwen-image-3.0`、`qwen-image-3.0-pro`。旧 `qwen-image-plus` 的生成能力需要独立核对旧版 DashScope API 与异步生命周期，不能使用 3.0 兼容端点和尺寸参数冒充已接通。
- 各家 API 请求必须先确认业务错误字段，不能因 HTTP 200 判定成功。Gemini inlineData 图片须依据返回的 mimeType 保存和分享，不能强制用 PNG 扩展名。
- 图像、语音生成/转写的同步等待不适用应用通用 30 秒网络超时，媒体传输拥有可取消的长耗时网络客户端。等待不会自动重试已经产生副作用的生成操作。所有创作 POST 请求体标记为不可重放，防止 OkHttp 在连接恢复、503 或认证 follow-up 中自动再发一次收费请求；只读查询和成果下载保留正常传输能力。


## 统一多模态运行时：任务与成果持久化

- **业务所有者唯一**：`LocalMediaCreationRuntime` 是主动多模态创作唯一执行入口；`LocalMediaStore` 的 SQLite 数据库统一保存视频任务及创作回执/成果，回执与成果共用同一事务记录。聊天界面不再维护重复的视频任务 Map。Work/Agent 运行中心暂不接管外部媒体任务，避免双写和跨 Feature 所有权冲突。
- **视频提交顺序**：冻结创作路由 → SQLite 先持久化 SUBMITTING 与原账户路线指纹 → 进程级 SupervisorJob 发出外部生成请求 → 成功获取远端 task ID 后持久化为 QUEUED → 手动只读查询 → 持久化终态和视频 URL。失败、取消或断电处于不确定提交时不盲目自动重试。
- **无法消除的崩溃窗口**：服务商已接受收费请求但客户端未收到其 task ID 时，本机无法判断远端是否完成。冷恢复会标记 `OUTCOME_UNKNOWN` 并要求去服务商平台核对；要彻底消除这段风险，需要服务商支持幂等提交键或可查询的请求身份。
- **账户身份匹配**：恢复查询绑定创作账户 ID、路由指纹、服务商、专业模型，不能自动改用当前聊天模型或其他账户。账户已移除时任务档案仍可查看，但查询会要求恢复原配置。
- **成果文件**：本轮新生成的 GPT/Gemini 图片和 MiniMax/OpenAI MP3 配音保存于 `filesDir/media-studio/`，而非会被系统清理的 `cacheDir`；按 provider/model/kind 记入 `LocalMediaStore`，支持跨会话查看、分享和确认删除。应用卸载或清数据仍会删除本地文件，重要成果可使用系统分享另行导出。
- **服务商在线图片**：MiniMax/Qwen 等返回的 HTTPS URL 只作为*临时成果链接*记录，不宣称图片已经离线保存。过期后仍需服务商续签 URL 或用户先前手动下载。
- **诊断与隐私**：不保存明文 API Key。创作记录中的提示摘要与传输诊断须区分；图片、视频和语音费用不可从文字 Token 账本推算。
- **验证**：`LocalMediaPersistenceRulesTest` 覆盖崩溃保守恢复、远端 ID 身份附着、终态防迟到覆盖、账户匹配以及文件/链接序列化。

## 媒体记录恢复与视频状态

媒体正常读写由 `LocalMediaStore` 的 SQLite 事务数据库接管。旧 JSON/SharedPreferences 首次读取先完整解码，回执、成果、视频任务与迁移标记在一次数据库事务中提交；失败回滚，不迁移为空历史。成功后旧 JSON 主备文件移动到 `media-studio/migration-archive/`，旧 preferences 保留但不再读取。归档仅供人工恢复，不是正常运行的第二事实源。已建立的数据库缺失或损坏会显示恢复错误，不能删除损坏数据库后假装空历史继续收费生成。

成果与回执在同一记录中原子完成；删除先提交逻辑删除，再清理本地文件，文件清理失败保留可重试标记。删除或重启均不会重读旧归档而复活卡片；运行中收费任务拒绝删除。所有媒体历史保留，页面按会话/时间索引默认读取 50 条，通过“加载更早记录”扩展，不再冷启动全量解析历史。

视频的服务商状态与本地交付状态分开：服务商成功但本地保存中断时可以恢复或手动重试下载，同一任务的下载合并为一次；可以用原账户查询已成功任务更新过期链接。这些操作不重新提交收费生成。临时图片链接仍不冒充永久下载。

MiniMax 原始视频状态 Preparing、Queueing、Processing、Success、Fail 在供应商边界归一化；Preparing 映射到排队中，Fail 映射到失败。依据：[MiniMax 官方视频状态查询](https://platform.minimax.io/docs/api-reference/video-generation-query)。

## 成果回到所属会话
- 新媒体创作请求在开始时冻结所属 `sessionId`：已生成图片、音频、转写文字以单张卡片直接进入当前聊天，视频任务从提交时进入同一位置并只更新其状态。旧版无 `sessionId` 的索引保留在档案，不跨会话泄露。
- 图片/CDN 返回链接优先安全下载到 `filesDir/media-studio/`，保留退化链接用于下载失败的恢复；MP4 生成成功后异步保存到同目录，本机文件存在时聊天卡片优先播放/分享本机内容。超过上限/服务商链接失效会明确显示，不能宣称已永久落盘。
- Work 现有 `artifactsForUi(sessionId)` 成果索引同步投射到对话尾部，文本和代码在消息中内联预览、图片缩略展示，其他文件可直接打开或分享；索引没有重新创造文件副本，也不把生成成果注入模型的角色对话历史。
- 创作提示词摘要作为本机卡片说明保存，最长 600 字；不保存 API Key。删除结果后卡片随事实索引消失。服务商远端付费视频在任务 ID 未知的异常窗口仍要求人工核实，不盲目重试。

### 同步创作的状态与费用保护

**真实代码路径**：创作面板 `submitImage/submitSpeech/submitTranscribe` 先在 `LocalMediaCreationJobStore` 持久化 `sessionId + 任务ID + 原始能力 + 模型 + 简短提示词`，由 `LocalMediaCreationRuntime` 的应用级 `SupervisorJob` 执行服务商请求。弹层关闭或转去其他会话不撤销已提交的付费请求。提交即以 `media-result:<任务ID>` 在对话中显示阶段卡；结果文件的 `LocalMediaResult.id` 与任务 ID 相同，成功后保留卡片稳定 key 原位替换为图片/音频/转写成果。此机制不会把创作成果伪造成模型对话文本。

**异常恢复与费用安全**：同步创作先持久化 `PREPARING`，发送 HTTP 前提交 `SUBMITTING`，确认服务商成果后提交 `SAVING`。准备阶段失败/重启为 `NOT_SENT`；明确拒绝为 `REQUEST_REJECTED`；服务商成功后的保存失败为 `SAVE_FAILED`；未确认请求结果的 `SUBMITTING` 在重启时恢复为 `OUTCOME_UNKNOWN`。记录原账户模型、会话及错误，明确提示用户先核对服务商记录，**不自动再次提交付费请求**。当前只保证任务事实可恢复，不表示可以在被系统杀进程时继续云端 HTTP 请求，也不能在服务商不支持幂等/任务查询时自动取回未知结果。删除媒体时一并清理关联回执，防止已删成果残留幽灵卡片。

**聊天内显示精修**：
- 图片按真实宽高显示纵图/横图；本机图片通过采样解码文件，不再因体积大于 12MB 直接当作无缩略图；可点图查看原图，加载与失败状态分离。
- 视频完成卡片保留一个明确播放动作，去掉重复按钮；播放器、分享和本地持久化沿用原实现。
- 配音卡增加持续时间、当前进度、拖动播放位置；切离会话释放播放器。
- Work 成果采用最新事件版本替代首次版本，并保持原位稳定 key；不再静默丢弃 20 条之前的成果。
