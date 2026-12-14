# 777 本地存储、归档范围与恢复

## 先选备份范围

| 导出范围 | 包含什么 | 不包含什么 |
| --- | --- | --- |
| 会话与附件 | 会话快照、事件库、附件清单和 `.dsh/attachments` 下已发布附件 | 媒体工作室的独立成果、其他工作区文件 |
| 含媒体工作室的完整导出 | 以上内容，加媒体工作室快照和纳入备份的原件 | 其他工作区文件、未由应用保存的远程内容 |

[存储入口](../app/src/main/java/com/labteto/dshmobile/local/runtime/LocalSessionStorageRuntime.kt)区分两种导出。[归档管理器](../app/src/main/java/com/labteto/dshmobile/local/session/SqliteSessionStorageManager.kt)把范围写入 `backup.scope.json`。不要把这两种导出当作整个工作区的备份。

## 已确认的边界

- **SQLite 是核心业务数据权威**：会话目录、消息历史、Session EventLog、Work/工具事实、用量和持久化恢复游标应通过正式存储接口读取和更新，禁止以旧 JSONL 文件扫描结果替代 SQLite 枚举。
- **JSON/Markdown 仍然是合法文档格式**：技能 SKILL.md、用户设置导出、经验归档、提示词和可版本化模板可以保留为文件。它们不能充当与 SQLite 冲突的第二份权威会话状态。
- **大体积图片、视频及音频优先保存在应用私有本地文件**；SQLite 管理其资源标识、归属、哈希、字节数、媒体类型、引用和状态。缩略图/小图可根据数据容量及读写需求采用 BLOB。
- **仅使用本地存储**；不引入云端同步或自行运营的服务器。外部 API 连接遵循既有用户授权边界。

## P0：已修复引用解析；破坏性自动清理暂时关闭

- 已提供从 SQLite Session EventLog 的 `historicalSources()`、SQLite 会话摘要、当前会话及待处理编辑器构建会话全集的引用收集方案；不再以扫描 `*.events.jsonl` 推断 SQLite 会话全集。**此引用收集方案尚未用于自动物理删除。**
- 引用收集支持 `local_image_ref` 与真实转录 `blocks.kind=image` / `attachment_id` 两种序列化格式。支持按会话读取可恢复快照、完整事件及前台模型历史。
- 任一权威来源读取失败时停止扫描；在真正具备原子引用写入和并发发布屏障前，App 启动时**不启动任何破坏性图片回收任务**，即便扫描无异常也不能删除。
- 运行中 Work、模型生成、未提交编辑草稿等写入窗口尚未建立全生命周期原子屏障；通过暂停自动 GC 避免与这些写入竞态。
- 底层 GC 函数仍保留容量与保留期策略，待数据安全屏障完善后再恢复应用自动调用。
- Android SQLite-only 历史会话 + JVM 跨会话引用、快照引用、异常阻断及容量压力测试作为基本回归。

## 资产目录：设计与实现的区别

下方是资源、引用关系的设计示意，不是当前数据库建表语句。正式表名见下文，清理条件仍需独立验证。

```text
assets(
  asset_id PRIMARY KEY, content_sha256 UNIQUE, media_type, byte_size,
  storage_kind, storage_path NULL, blob_payload NULL,
  created_at, state, schema_version
)
asset_references(
  session_id, message_id, asset_id, reference_kind,
  PRIMARY KEY(session_id, message_id, asset_id, reference_kind)
)
```

- `assets` 是资源清单；`asset_references` 是引用关系。单资源可被多会话、多消息复用；禁止仅凭删除一个会话就删除共享原图。
- BLOB 与文件路径互斥，文件必须局限于受控的本地资源根目录，校验路径、哈希、类型和大小。
- 通过事件写入/模型历史持久化的提交边界索引引用；不能从“曾在历史中出现过”推断仍然有效，编辑/删除/分叉都要更新存活引用。
- 删除采用标记待删 → 事务提交引用变更 → 延迟校验 → 删除文件 → 回写结果的可恢复状态机。重启后可以重试；任何错误均保留数据。
- 资源扫描、回填、哈希计算与缩略图生成在后台有限并行处理，不能阻塞会话切换或主线程。
- 迁移现有 `.dsh/attachments` 时必须先扫描/核验、建立引用和恢复点，再启用基于索引的清理；禁止边迁移边清空旧文件。

## 多库一致性与后续评估

会话快照和事件日志分库存储。WAL 优化单库并发，但不能让两个数据库自动组成一次事务。后续评估可对照以下路线：

1. **合并到一个核心数据库**：会话快照、事件与资源目录可以统一事务，适合要求严格原子性的链路。代价是迁移、兼容和锁争用评估。
2. **保留多库**：继续分离冷热负载，通过一致性导出锁、双库恢复检查点和恢复校验保障跨库备份，禁止将两库复制视为天然原子事务。

最终选择以 Android 16/17 实测为准，至少覆盖 10 万消息、图片引用压力、长时间运行、并行读写、杀进程、存储耗尽、损坏备份、删除重建和旧版本升级。

## 数据安全验收项

- 多会话引用同一图片，删除一条消息或会话后共享图片仍存在；
- SQLite-only 会话没有 JSONL 文件时，图片不会被误判为孤儿；
- 旧事件格式、快照、未完成草稿和损坏记录不能触发误删；
- 图片加入、编辑、移动、重复上传、重启、备份恢复及磁盘满均需分别验证；
- 会话切换只读取最近消息，历史滚动分页，不因为全量资源扫描产生卡顿；
- 枚举历史会话使用现有 `historicalSources()`，不能仅检查文件目录。

## 已接入的资源索引

- 当前[事件数据库](../app/src/main/java/com/labteto/dshmobile/local/session/SqliteSessionEventDatabase.kt)为 V7。资源表包括 `local_assets`、`local_asset_references` 和 `local_asset_locations`。只复制数据库不能恢复媒体原件。
- 选取文件和 MCP 图片经统一 `LocalAttachmentImporter` 发布后登记 SHA-256、相对路径、媒体类型和字节数，相同 SHA-256 的不同扩展名/媒体类型以资源位置别名方式分别登记，保证数据未被覆盖。
- 正式 `user/message`、`assistant/message` 事件写入时，在同一个 SQLite 事务内为已登记资源建立事件级引用。会话事件代际被删除时外键同步清理其引用；共享资源目录保留。
- 未登记的模型生成图片、既有旧附件和无法回填的历史，不因索引未覆盖被清理；老 GC 仍须完成权威会话事件 + 快照扫描，`local_asset_references` 尚不可独立充当删除依据。

旧素材回填、编辑与分叉后的活跃引用，以及工具生成的媒体需要分别检查。同一内容哈希可对应多个路径；不能仅凭索引引用数为零删除共享文件。

## 附件备份与恢复

- `SqliteSessionStorageManager.exportAll` 在两个 SQLite 快照之后将应用私有 `.dsh/attachments` 的已发布附件写入同一个 ZIP，另附 `attachments.manifest`，逐个记录原始文件名、大小与 SHA-256。未提交的 `.incoming-*` 等临时文件不会纳入备份。
- 导出/恢复均验证媒体清单与事件 SQLite 快照内的 `local_asset_locations`（或旧 `local_assets`）一致；数据库登记了原文件但文件不存在/内容不符，备份会明确失败，防止生成表面成功的残缺归档。
- 恢复先隔离解压，验证 SQLite 完整性、跨库游标、清单条目、附件字节哈希和文件路径；仅在全部校验成功后生成 `READY` 标记。下次启动前先无覆盖地安装并重新校验附件，再提交数据库，允许进程中断后幂等重试。
- 旧版两库 ZIP 若缺少附件清单，不可当作能还原媒体的完整归档。旧格式转换和当前 SQLite 恢复是不同入口，不能以空清单代替缺失原件。
- 备份和恢复涉及媒体清单、内容哈希、重试、同名冲突、损坏或缺失文件及 SQLite 升级。

## 旧版索引兼容

- 可见事件索引与历史资源表沿用原迁移路径。事件库版本与请求证据版本分开，见[请求增量存储](SESSION-STORAGE-REQUEST-DELTA-V4.zh-CN.md)。
- 对两个开发分支曾使用过的 SQLite v3 Schema，升级过程检查 `session_events.visible_hint` 实际存在性，缺失时补列和回填；已有列时避免重复修改；再升级/回填资源位置表。
- 自动图片物理 GC 仍关闭；备份恢复代码不以未完成回填的引用计数决定原文件删除。

## 流式导入与容量边界

- 设置页通过 Android 文件选择器传入 `InputStream`，导出写到 `OutputStream`。流式路径不要求把整个 ZIP 读进内存。
- `stageRestore(ByteArray)` 是兼容入口，压缩包上限 128 MiB。流式恢复的解压总量上限是 64 GiB；[会话附件清单](../app/src/main/java/com/labteto/dshmobile/local/session/SqliteSessionMediaArchive.kt)最多 100,000 个文件、清单最多 32 MiB。实际恢复还受可用空间和完整性校验限制。
- 备份只保留既有资料，不把只读旧会话或旧自动任务改作新的可执行任务。
