# 按变更影响选择验证

验证回答两个问题：这次改动影响什么，现有证据证明了什么。先看[开发环境](DEVELOPMENT.md)和[操作授权](../AGENTS.md)，再按下表选用适用项。以下是核对方法，不是某个提交已经通过的报告。

## 从改动找证据

| 改动 | 先检查 | 需要补充的证据 |
|---|---|---|
| 文字、链接、协作模板 | 对照当前代码、配置与实际消费者，核相对链接；表单还要核字段、必填项和私报入口 | 修改设计源时重建离线稿并检查同步。打包进应用的说明、模型指令或影响自动化的文件，按实际行为验证 |
| 业务、权限、模型或工具 | 正常路径、拒绝、取消、失败回执和受影响调用方；核对协议、身份和副作用 | 需要设备、服务或真实授权才能验证的部分单列；不能把模拟回执当成真实账户结果 |
| 存储、升级、恢复 | 旧档与新数据、迁移重入、失败保留、重启、删除后不复活 | 在授权的隔离环境以合成数据做安装、升级或恢复；保护原数据，未知副作用不自动重放 |
| 界面与可用性 | 通过真实入口执行操作，核结果、返回、旋转或重开，以及大字、输入法和无障碍等适用场景 | 记录包、设备和实际页面；设计原型、模拟器与物理设备证据分开，不以截图代替交互结果 |
| 架构与跨模块契约 | 对照注册、装配、调用、所有者及恢复路径 | [架构工作流](../.github/workflows/architecture3-callgraph-audit.yml)检查静态候选与边界；[全量联审](SYSTEM-AUDIT-GUIDE.zh-CN.md)另核动态行为和关联回归 |

本地入口示例，按需选用：

```sh
python3 tools/audit/check-docs.py
python3 tools/audit/test_scan_callgraph.py
python3 -m unittest discover -s tools/ci
python3 docs/design/v6/build-standalone.py --check
bash tools/dev/ai-toolchain.sh gradle :app:testDebugUnitTest
bash tools/dev/ai-toolchain.sh gradle :app:assembleDebug
bash tools/dev/ai-toolchain.sh gradle :app:assembleOptimized
```

## 自动执行范围

- [文档与设计源一致性](../.github/workflows/docs-consistency.yml)按路径触发。仅改根协作规范、Issue 表单等不一定触发；链接检查不判断说法是否仍符合产品。
- [Android 能力契约](../.github/workflows/android-capability-contract.yml)对匹配的 PR 执行共享模块与应用单测、Debug 和测试 APK 构建。[选择器](../tools/ci/select_android_checks.py)按变更选择设备组，手动触发此工作流时全选。UI 组为 API 36 与 37.0，市场和存储组为 API 36，使用 x86_64 模拟器。
- 冷启动装配和前台会话恢复改动也选择迁移组。界面、扩展与迁移使用[同一校验入口](../tools/ci/run_prebuilt_android_tests.py)，按应用包、测试包的顺序安装，并用实测 SHA-256 生成回执。设备组只执行各自登记的测试，不等同于整个 AndroidTest 源集。
- 聚合检查允许未选组跳过；查看本次计划、运行日志、实际用例和结果，不能从作业名“完整验收”推断所有测试或全部设备已跑。手动专项工作流也不是每个 PR 都会执行。

## 构建、设备与发版分开判断

1. [应用构建配置](../app/build.gradle.kts)中 Debug 和 optimized 都使用 `.debug` 后缀。optimized 关闭调试并启用代码和资源收缩；不能用 Debug 回归替代。工具链预热构建和离线安装验证的区别见[开发说明](DEVELOPMENT.md)。
2. 要证明候选包可用，记录目标提交和树、APK 摘要、包名、ABI、系统版本与设备类型。用同一个包安装，冷启进入主页，切换会话或受影响页面，返回并强停重开，核对实际恢复状态。升级另核基线版本、签名连续性与旧数据。无合适设备或同包证据时明确写未验证。
3. [发布工作流](../.github/workflows/release.yml)在主线判定是否发版，核稳定签名材料、版本与[包体校验](../.github/scripts/verify-android16-apk.sh)，包括最低系统、对齐、签名及 ABI。发布需保持版本递增，不将静态校验等同于设备安装或升级成功。合并、签名和发布仍须满足实际授权与保护条件。

说明结果时标出基线、做过什么、结果和缺口。目标代码、依赖或检查条件变化后，受影响结论重新核实；不要用旧结果、新增等待或削弱断言代替验证。
