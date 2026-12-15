# 777 文档导航

从[使用说明](../README.md)开始。页面按本分支的源码组织，不等于最新发行版。当前会话可普通回复或显式执行任务；旧对话从历史记录查看。是否已在设备上验证，另看同一候选的运行证据。

## 产品、架构与能力

- [架构 3.0](ARCHITECTURE.md)：Feature 所有权、共享能力、状态事实源与运行边界。
- [Android 当前能力](ANDROID-HARNESS-STATUS.zh-CN.md)与[待办路线](ANDROID-HARNESS-ROADMAP.zh-CN.md)：已实现能力、平台限制及待核实的问题。
- [工具操作指南](AGENT-TOOL-USAGE.zh-CN.md)、[App Server 内部接口](APP-SERVER-API.md)：真实调用及 UI 契约。
- [协议](PROTOCOL.md)、[兼容性](COMPATIBILITY.md)、[安全边界](SECURITY.md)。
- [本地数据与备份](LOCAL-STORAGE-ARCHITECTURE-20261024.zh-CN.md)、[会话证据增量格式](SESSION-STORAGE-REQUEST-DELTA-V4.zh-CN.md)。
- [模型能力合同](MODEL-EFFECTIVE-CONTRACT.zh-CN.md)、[预算](MODEL-BUDGET-POLICY.zh-CN.md)、[默认协议与回复通道](MODEL-PROTOCOL-REPLY-DEFAULTS-20261020.zh-CN.md)。
- [媒体能力](MEDIA-CAPABILITIES.zh-CN.md)、[MiniMax 接入](MINIMAX-ADAPTATION.zh-CN.md)、[Kimi Code 接入](KIMI-CODE-ADAPTATION.zh-CN.md)。
- 历史格式与兼容资料（非现役入口）：[人设图集与档案格式](PERSONA-V4.md)、[人物手记](CHAT-DIARY-SUBJECTIVE-V2.zh-CN.md)、[预置图片来源](PERSONA-PRESET-ARTWORK.zh-CN.md)。
- [内置技能来源与使用](skills/README.md)、[Agent 自我改进](AGENT-IMPROVEMENT.md)、[网络准入规则](NETWORK-ACCESS-IMPLEMENTATION-GUIDE.zh-CN.md)、[流式网络故障排查](ANDROID-STREAMING-VPN-RECOVERY.zh-CN.md)。

## UI 与设计资产

- [现行交互原则](UI-UX.zh-CN.md)、[手机端体验说明](design/mobile-ui.md)。
- [V6 设计资源入口](design/v6/README.zh-CN.md)、[当前原生实现规范](design/v6/V6-CURRENT-IMPLEMENTATION.zh-CN.md)、[实现与验证状态](design/v6/STATUS.zh-CN.md)。
- [路由与页面清单](design/v6/current-ui.json)、[可编辑原型](design/v6/mobile/index.html)、[独立离线稿](design/v6/mobile/app.html)。原型是静态演示，不替代 Android 原生行为验证。
- [V6.4 待实施设计目标](design/v6/V6.4-VISUAL-MATERIAL-GUIDELINES.zh-CN.md)：与生产已完成事项分开记录。

## 开发、审查与法律

- [本机开发](DEVELOPMENT.md)、[按需验证](VALIDATION.md)、[联审规范](SYSTEM-AUDIT-GUIDE.zh-CN.md)、[复用审计结论](SHARED-AUDIT-CONCLUSIONS.zh-CN.md)。
- [协作规则](../AGENTS.md)、[贡献指南](../CONTRIBUTING.md)、[变更记录](../CHANGELOG.md)。
- [协议对照与夹具](../tools/reference-validation/README.md)、[本机模块索引](../harness/README.md)。
- [安全问题私报](../SECURITY.md)、[第三方声明](../THIRD_PARTY_NOTICES.md)、[字体来源与许可](legal/fonts/PROVENANCE.md)、[字体子集构建](../tools/fonts/README.md)。

## 历史与兼容

[旧聊天交互](CHAT-FREE-RESPONSE.zh-CN.md)、[旧聊天运行时](CHAT-UNIFIED-RUNTIME.zh-CN.md)与 Chat Next 的[设计](design/chat-next/CHAT-NEXT-PAGE-ARCHITECTURE.zh-CN.md)、[验收设想](design/chat-next/CHAT-NEXT-UX-ACCEPTANCE.zh-CN.md)仅供追溯，不是当前入口或实现任务。旧档读取、迁移和导入导出以对应存储契约为准。一次性审查报告可经 [Git 历史](https://github.com/sy220284/777/commits/main/docs/)和 PR 讨论追溯。

## 文档维护

1. 功能变化核对生产代码和测试结果，在对应现行文档原位修订；一次性计划不再列为当前规范。归档前核对读者、脚本消费者、许可和历史数据兼容。
2. 区分已发布、当前分支、设计目标与历史。涉及验收结果时注明实际提交、产物和环境，不把阶段性 PR 状态固化成长期结论。
3. 影响 V6 路由、能力中心、图标或状态时，先更新页面清单及原型源，再由构建脚本同步离线稿；资源与许可保持完整。
4. 执行 `python3 tools/audit/check-docs.py` 和 `python3 docs/design/v6/build-standalone.py --check` 核对相对链接与设计源一致性。自动检查只覆盖[指定路径](../.github/workflows/docs-consistency.yml)，不代替文档事实核对。
