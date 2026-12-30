<h1 align="center">神言神语</h1>

<p align="center">
  <strong>一部 Android 手机，一个能对话、能调用工具、能持续处理任务的 AI 工作台。</strong>
</p>

<p align="center">
  原生界面 · 本机 Agent 内核 · 多模型接入 · 在会话里按需执行任务
</p>

<p align="center">
  <a href="https://github.com/sy220284/777/actions/workflows/runtime-user-journey.yml"><img alt="CI" src="https://img.shields.io/github/actions/workflow/status/sy220284/777/runtime-user-journey.yml?branch=main&style=flat-square"></a>
  <a href="https://github.com/sy220284/777/releases/latest"><img alt="最新版本" src="https://img.shields.io/github/v/release/sy220284/777?style=flat-square"></a>
  <img alt="Android 16+" src="https://img.shields.io/badge/Android-16%2B-3DDC84?style=flat-square">
  <img alt="arm64-v8a" src="https://img.shields.io/badge/ABI-arm64--v8a-6E4C9B?style=flat-square">
  <a href="LICENSE"><img alt="MIT" src="https://img.shields.io/badge/License-MIT-blue?style=flat-square"></a>
</p>

<p align="center">
  <a href="https://github.com/sy220284/777/releases/latest"><strong>下载 Android APK</strong></a>
  · <a href="docs/README.md">阅读项目文档</a>
  · <a href="CHANGELOG.md">更新记录</a>
</p>

---

## 这是什么

**神言神语**是一款开源的 Android 本机 AI 应用。提问、写作和执行任务都在同一个会话里。普通发送只请求回复；需要读取工作区文件、检索资料或检查代码时，输入目标后点「交给它执行」。

手机上的 Harness 内核负责会话、工具调度、工作区、状态记录与恢复。下文介绍本分支的实现；已发布 APK 的功能与版本以 [Releases](https://github.com/sy220284/777/releases/latest) 为准。

**不需要 root，也不要求电脑或自建云中继持续在线。** 但模型推理和部分外部工具需要网络与相应服务商授权；端侧运行不等于模型完全离线。

## 你可以用它做什么

| 想做的事 | 对应能力 |
| --- | --- |
| **日常问答和写作** | 发送消息或附上模型支持的材料，直接获取回复，不调用工具 |
| **让 AI 实际完成工作** | 任务规划、多轮执行、文件与 Git、终端命令、工具调用、结果与执行过程回看 |
| **处理复杂任务** | 子代理、Agent 团队、并行协作、任务状态、权限审批、中断恢复 |
| **扩展可用工具** | MCP、LSP、网页检索与读取、设备能力、技能及工作区工具 |
| **在对话中创作** | 在符合模型和账户条件时，使用图片、视频、配音、语音转写等多模态能力 |
| **掌握模型和消耗** | 配置多个模型，查看模型用量、搜索消耗和历史请求 |

可用能力取决于手机、模型和授权。开发检查参考[验证说明](docs/VALIDATION.md)。

### 从侧栏找到会话、文件和设置

「会话首页」回到当前对话，不会新建会话。要另起一页，点「新建会话」。侧栏可搜索会话标题、任务和文件路径；查消息正文请切换到会话内搜索。

- **项目与文件**：按来源查看任务文件、交付成果和本次对话文件。附件支持按原名查找，从预览打开所在目录后还能原路返回。登记文件夹不会自动把会话改绑到新项目。
- **任务与自动化**：按「待处理、运行中、定时、历史」查找任务。会话任务可回到原会话；周期任务可停止本次或暂停后续。「立即运行一次」确认后会实际执行，不是试算。
- **管理**：在手机侧栏原地展开。选「能力与连接」管理技能、插件和连接，或选「设置」配置模型、外观和权限。查看消耗进「用量与费用」，导出本机会话进「会话存储与备份」。

旧聊天和群聊记录标为「只读归档」。打开后可以查看、搜索；点「新建会话」从空白开始，不会带入归档内容。本分支开发候选已移除人物图库和日记入口，升级不会清空旧资料。

### 让 AI 执行任务

在输入区点「交给它执行」只对这条指令生效。Agent 可以根据目标规划步骤、请求权限、使用工具、读取结果并继续处理。想让多位助手共同处理这条草稿，打开「执行选项 → 团队协作执行」。这会增加用量，不会把之后的普通发送改成任务。

点会话标题查看「工作记录与交付」，从更多菜单的「本次对话文件」查看当前会话的文件。快捷建议会追加到草稿，点「撤销带入」可撤回这次追加。

例如，你可以提出：

> 检查这个项目的代码，列出能复现的问题，修复后运行相关测试，并把修改和验证结果交给我。

工具能执行哪些操作，取决于当前模型、设备权限、工具配置和审批策略。**“已经尝试执行”不自动等于“任务已完成”**。

### 多模态：成果直接回到会话

使用符合条件的 MiniMax 模型时，可从输入区的「+」进入多模态创作，按需生成图片、视频、配音或发起转写。转写是单独的创作请求。附件能否直接分析取决于模型、服务地址和协议。请留意服务可用性、账户额度和可能产生的费用。

## 快速开始

1. 打开 [GitHub Releases](https://github.com/sy220284/777/releases/latest)，下载并安装适合设备的 APK。
2. 首次打开可点「配置模型」，也可稍后从「管理 → 设置 → API 模型配置」配置所需服务商的 API Key。账户与授权条件满足时，可通过 **Continue with ChatGPT** 连接符合条件的套餐模型。
3. 输入一句「帮我把这段话改短」，附上原文，点发送。收到回复后，说明模型可以响应。
4. 要试工具时，先确认工作区已有可读文件，再输入「列出工作区顶层的文件名，不改动文件」，点「交给它执行」。按提示检查权限和审批范围。

文件、通知、相机、无障碍等权限按需开启。模型可以回复，不等于已经配置好执行工具。

**系统要求**

- Android **16 及以上**（minSdk 36；targetSdk 36；compileSdk 37）。
- 官方默认 APK 面向 **arm64-v8a** 设备；x86_64 主要用于自行构建及模拟器验证。
- 当前界面以 Android 手机为主要目标，部分能力还会受到屏幕、系统版本和厂商策略影响。
- 正式版版本号与安装包以 [Releases](https://github.com/sy220284/777/releases/latest) 为准，不能用源码目录中的回退版本号判断最新发行版。

完整兼容性说明：[COMPATIBILITY.md](docs/COMPATIBILITY.md)。

## 本机运行、数据和权限边界

神言神语的 Agent 内核、会话与历史数据、工具编排、工作区及运行记录在 Android 本机工作；当前发行版不需要远程 Harness 中继。

- **模型与外部服务**：调用云端模型、搜索、MCP 或多模态服务时，相关请求会按所选服务的接口发送至外部。请自行确认服务商的数据政策和计费规则。
- **凭据**：模型密钥与本机账户凭据使用 Android Keystore 加密保存；ChatGPT 登录不意味着应用可以读取你在 ChatGPT 中的历史会话或记忆。
- **工具执行**：文件、终端、网络和设备操作分别受工具规则、审批与 Android 系统权限限制。默认、手动、自动三种审批档位的风险不同，自动档位应谨慎使用。
- **恢复与记录**：会话事件、运行状态及部分任务检查点在本机持久化；对结果未知的高风险副作用不会在恢复时直接盲目重放。
- **平台限制**：Android 无法保证任意后台进程永久存活；本项目不承诺完整桌面浏览器、Windows/PowerShell 或任意桌面插件环境。

更多细节请阅读[安全边界](docs/SECURITY.md)与[原生 Harness 状态](docs/ANDROID-HARNESS-STATUS.zh-CN.md)。

## 它如何工作

```text
在会话输入区发起请求
  ├─ 普通发送 → 模型回复，不调用工具
  └─ 交给它执行 → 模型按需提出工具调用
                 ↓
             工具校验与审批 → 获准后执行 → 结果返回模型

会话记录保存消息、过程、结果和必要的恢复信息；界面展示回复与交付成果。
```

系统按**架构 3.0**组织为产品 Feature、Shared Capability、平台基础设施及极薄的进程运行内核。UI 展示业务运行结果，不另存一份任务状态。

架构与协议详情：[ARCHITECTURE.md](docs/ARCHITECTURE.md) · [PROTOCOL.md](docs/PROTOCOL.md)。

## 开发与构建

仓库采用 **Kotlin、Jetpack Compose、Gradle**。标准开发环境为 **Linux / WSL2 Ubuntu x86_64**；构建使用 JDK 27+，生成 JVM 21 目标字节码。当前 Android 工具链与依赖版本以[开发文档](docs/DEVELOPMENT.md)和 Gradle 配置为准。

项目的标准本地开发流程使用 GitHub Actions 生成并校验的工具链 Artifact，按需安装缺失组件，然后**离线构建**。请先阅读[工具链下载及安装步骤](docs/DEVELOPMENT.md)：

```bash
git clone https://github.com/sy220284/777.git shenyan-shenyu
cd shenyan-shenyu

# 查看本机还缺哪些构建组件
bash tools/dev/ai-toolchain.sh plan --profile build

# 从 main 最新成功的「开发工具链」工作流下载缺失 Artifact，
# 解压到同一目录后安装
bash tools/dev/ai-toolchain.sh bootstrap \
  --profile build \
  --artifacts-dir /tmp/shenyan-artifacts

# 检查环境并离线构建 Debug APK
bash tools/dev/ai-toolchain.sh check
bash tools/dev/ai-toolchain.sh gradle :app:assembleDebug
```

已有符合要求的工具和缓存会被复用。**不要把常规联网 Gradle 构建当作本仓库规定的工具链安装路径。** 构建 x86_64 模拟器包时，可以设置 `DSH_RUNTIME_ABIS=x86_64`；完整测试环境的额外 Artifact、Android 16/17 模拟器与 optimized APK 构建见[开发文档](docs/DEVELOPMENT.md)。

### 仓库结构

| 目录 | 职责 |
| --- | --- |
| `app/` | Android 应用、原生 UI、业务 Feature 与应用组合 |
| `core/` | 多模块共用的基础数据与网络工具 |
| `harness-core/` | 平台无关的 Agent、工具和会话核心契约 |
| `harness-runtime-android/` | Android 运行时、进程与终端能力 |
| `harness-interop/` | MCP、LSP、GitHub 等互通适配 |
| `harness-device-android/` | Android 设备能力 |
| `reference-validation/` | Harness 语义对照与回归验证 |
| `docs/` | 架构、功能、兼容、安全等文档 |
| `tools/`、`.github/` | 本地工具链、构建脚本与 CI / 发布流程 |

### 开发与检查

构建、测试和设备排障由开发者根据具体问题自行选择。

权威说明：[VALIDATION.md](docs/VALIDATION.md) · [贡献指南](CONTRIBUTING.md) · [工程规则](AGENTS.md)。

## 文档导航

- [系统架构](docs/ARCHITECTURE.md) · [原生 Harness 当前状态](docs/ANDROID-HARNESS-STATUS.zh-CN.md)
- [UI / UX 规范](docs/UI-UX.zh-CN.md) · [开发工具链](docs/DEVELOPMENT.md)
- [安全说明](docs/SECURITY.md) · [兼容性](docs/COMPATIBILITY.md) · [验证规则](docs/VALIDATION.md)
- [完整文档目录](docs/README.md) · [变更记录](CHANGELOG.md)

## 开源与来源

本仓库起源于 [`sorsama/deepseek-harness-mobile` 的 `e5f8c2f` 提交](https://github.com/sorsama/deepseek-harness-mobile/commit/e5f8c2f)，后续独立演进为 Android 应用 **`com.sy220284.dshmobile`**。官方 Harness 语义参考由 [`upstream/deepseek-harness.lock.json`](upstream/deepseek-harness.lock.json) 锁定，供差分验证使用；它不代表本应用是上游官方发行版。

项目中 sy220284 有权授权的部分采用 [MIT-NC（MIT No Claude）](LICENSE)，即在 MIT 基础条款之外禁止 Claude 及 Anthropic 运营的模型、代理与服务使用。上游与其他独立贡献维持原许可，见 [原 MIT 授权](LICENSE-UPSTREAM-MIT)；第三方许可及声明参见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。历史已授予的权利不因本次调整撤销。安全问题请按 [SECURITY.md](SECURITY.md) 中的方式私下反馈。
