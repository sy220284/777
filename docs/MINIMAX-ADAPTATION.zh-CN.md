# MiniMax 模型与官方技能接入

设置 → 模型配置 → 添加模型：MiniMax 新增预置为 `MiniMax-M3.1-Flash` 和 `MiniMax-M3`，默认使用 Anthropic Messages。这里描述的是 777 客户端实现，不承诺账户已开通、设备已验收或生成免费。

## 型号与协议

- M3 可选择快速直答或思考；M3.1 Flash 的最低思考档是 `low`，不能关闭。已保存的 M3.1 Flash Preview 继续使用原有思考参数。M2.x 没有关闭思考的开关，旧档案可以读取，不再作为新增预置。
- 新预置使用 `https://api.minimaxi.com/anthropic/v1`。已有官方 `/v1` Chat Completions 配置继续按原协议发送；同名代理不继承官方能力。识别逻辑见 [LocalMiniMaxPolicy](../app/src/main/java/com/labteto/dshmobile/local/model/LocalMiniMaxPolicy.kt)。
- 预置上下文与本地执行片是两种限制，见[模型预算](MODEL-BUDGET-POLICY.zh-CN.md)。
- OpenAI 兼容格式按型号处理思考字段：M3.1 Flash 已原生分离，旧型号保留原有分离参数。私有思考明细仅在同一路由的工具续轮中回传。
- 两个新增预置都关闭温度调节；[Messages 适配器](../app/src/main/java/com/labteto/dshmobile/local/model/AnthropicMessagesClient.kt)不会向官方 MiniMax 发送温度参数。思考深度不是温度。
- 接收 HTTP 200 内的 base_resp 错误，保留余额或权限失败原因，避免显示缺少正文或自动重复扣费调用。

## 全链路核对

| 使用过程 | 777 当前行为 |
| --- | --- |
| 配置与模型选择 | LocalModelPresets / LocalModelProfile；保留现有国内配置，识别 api.minimaxi.com、api.minimax.cn、api.minimax.io，代理不冒充官方能力 |
| 会话与任务 | `LocalModelGateway` 按当前请求的模型、授权和协议选择适配器。普通回复不提供工具；显式任务仍须通过工具权限与审批。 |
| 子任务、自动任务及辅助模型 | 沿用既有模型运行时、路由选择及拥有者；使用已选 MiniMax 路由时消费同一能力表与协议适配 |
| 连续工具使用 | OpenAI 私有 replay 保存思考明细，Anthropic 现有原始 thinking/text/tool_use 无损回放继续使用；不将思考当成用户可见进度 |
| 流式、失败、取消与重试 | 延续既有终态验证、取消贯通和接纳后不盲重试；新增 MiniMax 业务错误识别，无第二套重试机制 |
| 图片与视频 | 仅官方 M3、M3.1 Flash 及兼容 Preview 的 Anthropic Messages 路由可直接发送视频。单次最多 1 个 MP4 / AVI / MOV / MKV，文件不超过 44,000,000 字节；请求体上限 64,000,000 字节。M2.x 和 Chat Completions 不继承该视频能力。 |
| 用量与缓存 | 消费实际 usage / 缓存计数，不估算费用；本次未新增显式收费缓存写入、优先服务档位或原生服务端工具 |
| 技能发现与执行 | 目录提供简介，选择或固定技能后加载规则，按需读取资料。技能不能替代运行环境或授权。 |

模型资料并不替代账户资格或真实服务验证。普通 API Key、M Plan 订阅密钥、媒体 API 权限需按官方说明区分。

## 预置的官方技能

固定来源：MiniMax-AI/skills，提交 `60aaae52bb2af8162732751a4332f62a5fef518b`。

手机端预置 **3 项 MiniMax 技能**。每包以 `MOBILE.md` 为入口，`CLI.md` 是上游命令参考，其中的 `MiniMax-M2.7` 等示例默认值不控制 777 的模型设置。

| 技能 | 当前可做什么 |
| --- | --- |
| [媒体创作](../app/src/main/assets/minimax-skills/minimax-media/MOBILE.md) | 先核对创作账户和权限。图片、视频、配音、转写是[独立创作服务](MEDIA-CAPABILITIES.zh-CN.md)，不是会话的自动预处理。 |
| [音乐创作](../app/src/main/assets/minimax-skills/minimax-music-gen/MOBILE.md) | 可准备曲风、歌词和制作参数。原生目录没有歌曲生成项，不能把配音当歌曲。 |
| [歌单策划](../app/src/main/assets/minimax-skills/minimax-playlist/MOBILE.md) | 用已有资料设计歌单；制作封面或歌曲要有明确需求、可用工具及相应权限。 |

任务信息已经齐全时直接使用，不再逐项问一遍。只有需要 CLI 独有能力、设备已有受控环境且用户同意时才走 CLI；不自动安装、不把凭据写进命令或产物。

### 旧技能如何保留

[技能目录](../app/src/main/java/com/labteto/dshmobile/local/tools/LocalMiniMaxSkillCatalog.kt)与[迁移实现](../app/src/main/java/com/labteto/dshmobile/local/tools/LocalSkillManager.kt)区分两批退役预置：

- Android、iOS、React Native、Flutter、PDF、GIF：归档到 `.dsh/retired-skills/minimax-mobile-v2`。
- 前端、全栈、着色器、PPT、Excel、Word：归档到 `.dsh/retired-skills/minimax-desktop-v3`。旧文档的九项清单包含这六项，不再适用。

保留历史资料、用户修改、许可和来源。退役的是预置技能入口，不是对其他工具能否处理这些文件格式的判断。

## 验证范围

回归时分别检查新建与旧档、协议切换、视频格式和体积、思考字段、工具续轮、业务错误、旧技能归档及用户编辑保留。服务商账户、真机长任务和付费生成需另有实际验收记录。

官方依据：
- https://platform.minimax.io/docs/api-reference/text-openai-api
- https://platform.minimax.io/docs/api-reference/text-anthropic-api
- https://platform.minimax.io/docs/guides/text-m3-function-call
- https://platform.minimax.io/docs/api-reference/anthropic-api-compatible-cache
- https://github.com/MiniMax-AI/skills
