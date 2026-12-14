# Contributing

感谢你参与 777 / 神言神语。

贡献前请先阅读：

- [AGENTS.md](AGENTS.md) —— 任务范围、工程协作与操作授权
- [README.md](README.md) —— 当前产品与架构概览
- [docs/README.md](docs/README.md) —— 当前文档入口

## 环境

项目标准宿主是 Linux / WSL2 Ubuntu x86_64。构建需 **JDK 27+ 且含 javac**，Java/Kotlin 编译目标是 **JVM 21**。Android 编译平台 37，应用最低与目标 API 均为 36。版本见[工具链清单](tools/dev/toolchain-versions.env)与[应用配置](app/build.gradle.kts)，不要随手升级。

先按[开发说明](docs/DEVELOPMENT.md)检查环境，仅从 main 成功的工具链产物补齐缺项，然后离线构建：

```sh
bash tools/dev/ai-toolchain.sh plan --profile build
# 补齐所列缺项后：
bash tools/dev/ai-toolchain.sh gradle :app:assembleDebug
bash tools/dev/ai-toolchain.sh gradle :app:assembleOptimized
```

## 仓库结构

```text
app/                      Android UI、组合根、本机 Harness 产品能力
core/                     本机复用的序列化 DTO、JSON 编解码及 HTTP 通用工具
harness-core/             平台无关 Agent 核心
harness-runtime-android/  Android 进程 / 持久终端
harness-interop/          MCP / LSP
harness-device-android/   Android 设备能力
reference-validation/     官方 Harness 差分验证
```

app 内采用架构 3.0 的模块化单体：产品业务归所属 Feature，跨 Feature 中立能力归 Shared Capability，Feature / Provider 构造集中在应用组合根，UI 只通过 presentation / Feature API / projection 消费。

新增功能先确定领域 Owner、共享能力边界、公开 Port、生产装配和状态事实源；`LocalRuntimeKernel` 只负责进程 start-once、生命周期 scope、bootstrap / recovery 触发和初始化失败投影。

## 开发规则

### 影响范围

按 [AGENTS.md](AGENTS.md) 确定影响范围与授权。纯编辑核对上下文、链接和消费者；行为变化核查受影响的真实入口、所有者、下游与异常恢复。先解决根因，不以删除测试换取通过。全量联审才使用[系统联审规范](docs/SYSTEM-AUDIT-GUIDE.zh-CN.md)的完整流程。

### UI

- 用户可见文本进入字符串资源。
- 复用现有 Design System。
- 不在主页面堆低频诊断。
- 同一会话区分普通回复和显式执行任务；历史归档只读，不重新开放旧聊天或群聊的发送入口。
- streaming 热路径避免整棵状态重建。
- UI 改动同时检查窄屏、大字号、输入法、浅色 / 深色和返回行为。

### 协议与数据

- 共用 JSON 解码契约对未知字段保持兼容，不能为了清退远程入口破坏本机使用的 DTO。
- 不依赖猜测的 Harness 版本分支行为。
- 本机 Session Event Log 是主要事实源。
- 运行恢复不能盲目重放结果未知的副作用。
- 本地 Token 总量只采用成功响应实际返回的 API usage；失败或未返回 usage 的请求只做诊断，不估算供应商最终计费；prompt breakdown 不重复计数。

## 构建与调试

按[验证说明](docs/VALIDATION.md)选择构建、单测或设备回归。区分已检查、未执行和受阻的部分。

## PR

PR 标题和描述使用中文，说明改动的功能与原因。


## 发布

[发布工作流](.github/workflows/release.yml)依据正式发行与退役记录中已保留的最高版本计算下一修订号，经 `DSH_VERSION_NAME` 注入。没有匹配的保留号时，使用 [版本兜底](.github/release-version)；本地未注入版本时也读取此文件。不要手工同步多个版本号。

合并到主线会触发发布判定；应用内置说明属于客户端资产。签名、版本、安装与升级验证见[验证说明](docs/VALIDATION.md)。退役记录可触发远端操作，不当作普通历史文本编辑。
