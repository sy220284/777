# V6 · 当前实现与设计状态

> **核对范围**：本分支基于 `af19d8a6` 的开发候选 的原生源码、[导航清单](current-ui.json)和[离线设计稿](mobile/app.html)。本表不宣称已发布、通过同版本 Android 实机测试或同步 Figma。

## 手机阅读与操作检查项

- 通用按钮与菜单操作文字自然换行；不通过省略号隐藏操作含义。
- 选项条按真实字号测量。文字全部放得下时等分，否则横向滚动；选中项进入可见区域。
- 工作区的导入和选择文件按条件直接显示；「更多操作」按条件提供管理项目、代码审查和打开下载；下载路径随菜单按需呈现，减少文件列表上方的重复操作行。
- 权限项的名称、说明与授权动作分层排布；强调色标签随字号增宽，使用正文语义色。

## 代码已确认的约束

- 5 条主路由。HOME 使用统一会话；普通发送不调用工具，按「交给它执行」才为该指令申请工具能力。团队协作从执行选项提交，只对本条生效。旧档只读，不续写。
- 侧栏直接进入会话首页、项目与文件、任务与自动化；管理菜单再分能力与连接、设置。旧资料仍兼容，图库与日记不能重新打开。
- 设置有 20 个目的地，含根和搜索。「检查更新」是操作；消耗与符合条件的套餐额度位于「用量与费用」。
- [设置首页](../../UI-UX.zh-CN.md#设置首页)分四组十项；需实测从能力设置跳转审批后能否原路返回，核对旧称搜索和备份范围。
- 助手正文全宽阅读，用户消息使用气泡，执行步骤留在同一时间线。
- 全局 L1–L5 场景同源、壁纸按区域取色、动效受 `SyMotion` 统一控制；通用输入、视觉和无障碍详见规范。旧 `Ds` 绘制组件不得重新进入新页面。

## V6.4 设计目标与实现进展

| 优先级 | 设计问题 | 目标验收 | 检查状态 |
|---|---|---|---|
| P0 | 强调色上的文字对比 | 八色卡 × 双主题 × 正常/按下实际对比 | 已有语义前景与对比度修正，待同版本复核 |
| P0 | 玻璃透明度最终合成后可能低于目标对比 | 极端壁纸 + 真实区域 + 合成顺序校验 | 待按当前实现复核 |
| P1 | 部分平台控件位置取色为固定中段 | 文本框/Chip/卡片相同位置使用同一采样背景 | 待按当前实现复核 |
| P1 | 菜单/Sheet/Dialog 共用单一 L4 外观 | 三类浮层同源但有不同阴影、边缘和阅读密度 | 待按当前实现复核 |
| P1 | 文档参数脱离当前实现 | 当前值与待实施值分离；后续 CI 对比关键令牌 | 当前文档已修订，自动门禁待扩展 |
| P2 | 组件光线过重与场景动效不足 | 改善材质层次、反馈动效与实际使用体验 | 设计目标已定义 |

## 已实现交互与验证层级

| 现有体验 | 生产实现 | 已有测试源（不等于本轮执行） | 设备视觉结果 |
|---|---|---|---|
| 全宽阅读、操作按需展开 | `LocalHarnessMessageComponents` | `WorkReplyTimelineVisualTest` 覆盖部分 Work 状态 | 待实测 |
| 历史阅读锚点、自动分页 | `LocalTranscriptVisibleWindow`、`LocalTranscriptPagingUi` | `LocalTranscriptVisibleWindowTest`、`LocalTranscriptPagingAndroidTest` | 待实测 |
| 大字设置行纵排 | `SyCategoryRow`、`AppSettingsComponents` | `SettingsRowIconVisualTest` 仅覆盖图标与点击，字体仍需补测 | 待实测 |
| Work 六态、结果未知和回执 | `LocalWorkTimelineStepRow` | `WorkReplyTimelineVisualTest` | 待实测 |
| 导航手势与状态恢复 | `LocalFeatureAnimatedHost` | `LocalNavigationAndTimelineStressTest` 覆盖部分导航逻辑 | 待实测 |

交互细节见 [已实现交互契约](V6-IMPLEMENTED-INTERACTION-CONTRACT.zh-CN.md)。

## 原生场景验收（按实际产品，而非旧 38 屏编号）

| 场景与入口 | 关键状态 / 交互 | 源码/任务 | 设计状态 |
|---|---|---|---|
| HOME · 阅读 | 侧栏搜索、普通无工具回复、长文本、IME、滚动锚点 | `LocalConversationSurface`、`LocalHarnessMessageComponents` | 待实测 |
| HOME · 执行 | 普通发送不升级、团队单次提交、审批/提问、排队/立即调整、待发项停止确认、成果 | `LocalConversationComposer`、`LocalWorkTimelineStepRow` | 待实测 |
| 只读归档 | 查看、搜索、返回；无发送和续跑；新会话不带入旧记录 | `ArchivedSessionSheet` | 待实测 |
| 旧入口兼容 | 旧路由不能打开；历史资料和侧栏头像保持可读 | `LocalFeatureCatalogTest`、`RetiredLibraryCompatibilityAndroidTest` | 待实测 |
| 侧栏与管理 | 首页不新建；项目、任务直达；管理菜单先返回再关侧栏 | `LocalSessionDrawer`、`DrawerManagement` | 待实测 |
| WORKSPACE | 会话附件原名查找、跨页定位与失败重试、所在目录原路返回、筛选外选择提醒、成果版本与当前预览、项目移除确认 | `LocalWorkspaceFilesDialog`、`WorkspaceDirectoryLocationUiTest` | 待实测 |
| TASKS | 四分类、请求过期、关闭与拒绝的区别、停止本次与暂停后续、历史回执回原会话 | `TasksScreen`、`TaskBoardContent`、`TaskBoardInteractionTest` | 待实测 |
| TOOLS | 已添加／发现、本地查找、技能与连接器详情、安装授权、返回及异常 | `ToolsScreen` | 待实测 |
| SETTINGS | 设置搜索、定位和返回；模型、账号、消耗、记忆、权限、通知、诊断 | `SettingsScreen` | 待实测 |
| 外观全局 | 双主题、壁纸/纯色、环境光/对比/透明度滑块、无白底弹层、系统减少动效 | `ShenyanFoundation`、`ShenyanMaterialColor`、`AppearanceSettingsComponents` | 待实测 |
| 搜索/媒体/系统弹层 | 单列菜单、四项加号入口、焦点、权限、文件选择、取消/错误/结果不明 | 对应 Feature UI / Host | 待实测 |


## 视频审计遗留的持续回归场景

以下场景来自历史审查，仍须在待验收版本上核对：

- 全屏技能详情在双主题、壁纸和放大字号下有清晰阅读底板；长标题、安装状态、授权与系统返回均可用。
- 工作区可由三层以上路径直接返回上级；长文件名可查看完整路径，文件选择、项目管理、代码审查、导入、下载均可到达。
- 旧栈、外部指令和交互文档不应恢复退役页面；普通归档仍可阅读和查找。模型价格单位在窄屏、大字号下仍完整。
- 任务编辑器在软键盘先消耗系统返回时，可继续关闭编辑器、返回任务根页，再返回会话；须验证真实页面终态。

这些是回归检查项，**不将历史截图或存在测试代码算作本次设备验收通过**。

## 关闭条件

1. 更新现有页面清单与 Compose 入口的对应关系。
2. 工具、技能页面继续完善窄屏布局、放大字体和 TalkBack 体验。
3. Figma 可访问后同步可编辑节点、语义变量/组件/场景，并复查画板对比；未访问或失败时保持“待同步”。
4. 每次入口调整、统一视觉 Token 或移除功能时同步本台账、[规范](V6-CURRENT-IMPLEMENTATION.zh-CN.md)、[机器清单](current-ui.json) 和 [离线设计稿](mobile/app.html)，旧 ZIP 不参与继承。

## 新版设计交付核对

- 核对 SVG 实际内容、[图标规范](V6.3-ICON-SYSTEM.zh-CN.md)与 HTML 内嵌映射，不能把 22 枚目录图标当作 22 个功能入口。
- 检查设置搜索、统一输入、归档只读、管理菜单及退役入口不可达；预览不使用真实账户、存储、用量或模型。

## 历史验证范围

PR #926 的设备记录对应当时的 `f3017b63` 和 777.397 等对照版本。之后的增量、能力与连接调整、图集与会话变更不能继承这些结论。历史发布包、外部 PNG 和在线画板未纳入本次原生验收。
