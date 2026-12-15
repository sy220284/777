# 神言神语 V6｜Android 手机设计资源

本目录对应本分支的原生界面，核对的是基于 `af19d8a6` 的开发候选。页面以 Android Compose 为准。离线稿展示合成数据，不连接模型、账号、设备或真实文件，不作为发布、在线画板或 Android 实测凭证。

## 从哪里看

- [手机交互指南](../../UI-UX.zh-CN.md)：首启、普通发送、单条「交给它执行」、「执行选项 → 团队协作执行」、历史归档与返回。
- [现行实现规范](V6-CURRENT-IMPLEMENTATION.zh-CN.md)与[机器清单](current-ui.json)：5 条主路由、20 个设置目的地（含根和搜索）。旧图库和手记入口已移除，旧记录只读。
- [离线设计示意](mobile/app.html)：下载后用浏览器打开。在同一会话试「发送」「交给它执行」及「执行选项 → 团队协作执行」，打开侧栏查看标有「只读归档」的示例。上方切换典雅白和磨砂黑。
- [交互契约](V6-IMPLEMENTED-INTERACTION-CONTRACT.zh-CN.md)：正文、滚动锚点、键盘、工作步骤、回执、返回及辅助功能。
- [图标规范](V6.3-ICON-SYSTEM.zh-CN.md)、[双主题画廊](icon-gallery.html)、[首组向量](sy-entry-icons.svg)和[文件图标](assets/file-icons-preview.svg)：图形是可复用资产，不是可点击入口清单。
- [动效](V6-MOTION-EXPERIENCE.zh-CN.md)、[原生场景采集](SHENYAN-ATLAS-10.zh-CN.md)、[待实施的 V6.4 目标](V6.4-VISUAL-MATERIAL-GUIDELINES.zh-CN.md)与[验收台账](STATUS.zh-CN.md)：区分现有实现、后续方向和待测场景。

## 如何维护

在 `ShenyanFoundation.kt` 核对 `SyColors / SyMetric / SyMotion / SyMaterialPolicy`。区域取色与文字对比见 `ShenyanMaterialColor.kt`，材质层见 `ShenyanMaterial.kt`。系统跟随是设置策略，不是第三套主题。页面布局需额外核对 320/360/393/412dp、系统放大字体和减少动效。

编辑 [HTML](mobile/index.html)、[CSS](mobile/v6.css)、[JS](mobile/v6.js)和 SVG 后，从仓库根目录重建单文件预览，不要另改生成稿：

```sh
python3 docs/design/v6/build-standalone.py
python3 docs/design/v6/build-standalone.py --check
python3 tools/audit/check-docs.py
python3 docs/design/v6/audit-all-icons.py
python3 docs/design/v6/sync-design-package.py --source docs/design/v6 --output /tmp/shenyan-v6.3-design.zip
```

导出 ZIP 按脚本清单选择源文件与资源，未收录的指南和应用代码请在仓库中查看。历史 ZIP、原型截图与旧 PR 记录不能覆盖当前导航，也不能充当设备验收。
