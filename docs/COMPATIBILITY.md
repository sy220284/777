# Compatibility

本文只描述当前版本的支持矩阵。

## 777

```text
Version fallback: .github/release-version（本地构建和发行流程的兜底值，不是最新已发布版本号）
minSdk: 36
targetSdk: 36
compileSdk: 37
Java / JVM target: 21
Kotlin: 2.4.20
AGP: 9.4.0
```

| 系统与处理器 | 当前支持范围 |
| --- | --- |
| Android 16 及以上 + arm64-v8a | 官方 APK |
| Android 16 及以上 + x86_64 | 自行构建调试 APK，供模拟器验证 |
| Android 15 及以下系统、仅支持 32 位 ABI 的设备 | 无可安装的 APK |

安装前在系统「关于手机」中检查 Android 版本。已连接 ADB 的设备可用 `adb shell getprop ro.product.cpu.abilist` 检查是否包含 `arm64-v8a`。官方发布流程验证最低系统版本、签名、APK ABI 和内置 Node.js、Python、Git 运行时 ABI。

## 本机运行环境

本机 Harness 运行在 Android 应用进程内。

默认发行 ABI：

```text
arm64-v8a
```

模拟器 / x86_64 构建：

```sh
DSH_RUNTIME_ABIS=x86_64 bash tools/dev/ai-toolchain.sh gradle :app:assembleDebug
```

当前 APK 内工具运行环境包括：

- Node.js
- Python
- Git
- Android shell / managed process
- MCP HTTP / stdio
- LSP 客户端
- Android accessibility / notification / virtual display providers

这些运行时是 Agent 工具环境，不承载 Harness Core。

## 本机语义基线

当前锁定：

```text
deepseek-ai/deepseek-harness
0.2.1-alpha.1
5badb15009ae1756c3afe0ae0cef1faafc290ccc
Session format reference: V4
```

来源：

```text
upstream/deepseek-harness.lock.json
```

这个版本只用于本机原生 Harness 的差分验证。

## 平台差异

Android 本机模式目标是语义等价，不要求复制桌面宿主的物理实现。

不会承诺桌面等价语义的能力包括：

- 任意 Node 包动态插件 / 热重载。
- PowerShell / Windows 工具。
- 完整桌面 Chromium / Stagehand 宿主。
- 桌面 Office 转换链。
- Android 系统无法保证的秒级常驻调度。
- 任意外部进程在应用进程被系统杀死后透明续跑。

遇到平台限制时必须显式降级或标记不支持，不能伪装成兼容。

## 验证

以下是兼容性验收目标，不是每个 PR 已执行的结果：

- 官方 fixture provenance。
- `reference-validation`。
- 核心与 Android 单元测试。
- Android 16 / Android 17 仪器测试。
- optimized APK 安装 / 启动。
- 当前 main + PR head 的最终组合 CI。

[Android 能力契约工作流](../.github/workflows/android-capability-contract.yml)按变更路径触发。JVM 测试、x86_64 调试 APK 与测试 APK 构建、模拟器运行分别记录；界面、扩展和迁移任务还受检查计划控制。不能把跳过写成通过，也不能从模拟器结果推断发布 APK 或真实设备已经验收。详见 [VALIDATION.md](VALIDATION.md)。

## MCP Schema 兼容

原生工具与外部 MCP 工具参数均采用 JSON Schema Draft 2020-12 默认方言，并识别标准引擎支持的显式 Draft 4/6/7/2019-09。参数 Schema 由 `com.networknt:json-schema-validator:2.0.8` 编译，共享 kotlinx.serialization 运行库保持现有 1.7.3。定义进入共享 Tool Registry 时编译一次并由注册对象持有；普通调用、tool_call 与 Code Mode 共用该编译结果，输入在执行前统一校验并按权限审批，不存在未校验的兼容旁路。

跨网络引用资源不隐式下载；服务应把工具依赖的定义放在自己的 `inputSchema` 内。无法解析的引用或不支持的方言会给出具体未注册原因，服务中其他有效工具可继续使用。`format` 按所选 JSON Schema 方言的 assertion/annotation 语义处理；它不替代实际网络工具的目标与权限验证。
