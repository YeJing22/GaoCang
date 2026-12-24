# 稿仓 v2 架构修复与验收记录

基线为 `feat/product-v2` 的 `7aad89a`。本轮完成于 2026-12-24。对应 [原始盘点](architecture-review-v2.md)、[逐项复核](architecture-review-v2-findings.md) 和 [界面精修清单](v2-repair-ui.md)。

这轮保留 JSON 与内容寻址原图作为权威数据。没有批量迁移存量 ID、拆分实体表、改写个人稿库或自动合并同步副本。新数据使用 ULID，仍可读取原有短 ID。新增字段以向后兼容方式保存，快照和 OCR 索引可按需重建。

## 修复范围

| 批次 | 已落地的行为 | 关键代码与回归依据 |
| --- | --- | --- |
| 1 · 正式记录与冲突 | 浏览只接受正式文件名与内部 ID 一致的稿件。维护路径单独严格核验版本、引用结构、回收记录及冲突。坏表不初始化为空表，相关操作在无法核验时停止。体检保留两份文件，报告相对路径和可判定的差异字段，避免抄出金额与备注。 | [目录与表](../core/src/main/kotlin/com/yejing/artvault/VaultMetadata.kt) · [严格读取](../core/src/main/kotlin/com/yejing/artvault/VaultRecords.kt) · [体检](../core/src/main/kotlin/com/yejing/artvault/DoctorCore.kt) · [完整性测试](../core/src/test/kotlin/com/yejing/artvault/VaultIntegrityTest.kt) |
| 2 · 写入、撤销与恢复 | 普通操作的录制限定到本次协程，写入前逐步落保护记录，未完成时反向核对恢复。对编辑表单核对可被覆盖的字段，对独立星标、参考和关联按最新原文合并。头像文件与角色资料一起撤销。保留最近五步历史，主动删稿与删单版只进回收站。 | [操作日志](../core/src/main/kotlin/com/yejing/artvault/OperationJournal.kt) · [回放](../core/src/main/kotlin/com/yejing/artvault/JournalTransaction.kt) · [稿件命令](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt) · [实体测试](../core/src/test/kotlin/com/yejing/artvault/MetadataIntegrityTest.kt) |
| 3 · 资料维护与导入 | 删实体前检查引用，关联写入核对双端，合并画师按变更前的实际分账归并。文件夹导入在两端共用归档和实体解析。建档失败、已有 ID 被占用、缺失的版本选择、CSV 写入失败不再被当成完整成功。0 元与未记价分别处理。 | [实体命令](../core/src/main/kotlin/com/yejing/artvault/EntityCommands.kt) · [文件夹导入](../core/src/main/kotlin/com/yejing/artvault/FolderScanCore.kt) · [建档与追加版本](../core/src/main/kotlin/com/yejing/artvault/VaultImportCore.kt) · [写入结果测试](../core/src/test/kotlin/com/yejing/artvault/WriteOutcomesTest.kt) |
| 4 · 清理与相册 | 引用清理和恢复先给出受影响项，确认时重新核对。相册预览、校验只读，确认绑定原计划、清单、来源与待覆盖或移除文件的摘要。确认后新增的文件不会被加入清理。复制失败、取消和来源变化均会阻止旧文件清理。单个归档按 ID 与唯一归属隔离同名目录。 | [引用清理](../core/src/main/kotlin/com/yejing/artvault/ReferenceRepair.kt) · [回收站](../core/src/main/kotlin/com/yejing/artvault/Trash.kt) · [相册来源](../core/src/main/kotlin/com/yejing/artvault/AlbumFiles.kt) · [预览与执行](../app/src/main/java/com/yejing/artvault/Mirror.kt) · [相册测试](../app/src/test/java/com/yejing/artvault/MirrorProtectionTest.kt) · [维护测试](../core/src/test/kotlin/com/yejing/artvault/MaintenanceSafetyTest.kt) |
| 5 · 范围与页面状态 | 搜索预览、计数、应用、详情与海报共用范围解析。组合能区分显式「稿件」与跟随视角。回顾多选结果回到原页，待整理版名转入详情页内编辑。切库重置详情、选择与旧库操作提示，暂时打不开的目录保留原选择。 | [范围](../app/src/main/java/com/yejing/artvault/MobileWorkflow.kt) · [路由](../app/src/main/java/com/yejing/artvault/MainRouting.kt) · [加载](../app/src/main/java/com/yejing/artvault/VaultStore.kt) · [范围测试](../app/src/test/java/com/yejing/artvault/ScopeRegressionTest.kt) · [路由测试](../app/src/test/java/com/yejing/artvault/MainRoutingTest.kt) |
| 6 · 索引、识别与海报 | 快照核对文件清单，局部刷新不重写全部缓存。按稿件列表共用 ID、反链、参考、回顾与分类汇总。双端相似图分组在后台执行并支持取消，忽略组先过滤再限量。OCR 区分空结果、失败重试与缩略图来源。海报分页和几何排布下沉共享核心，手排时保留阅读顺序。 | [快照测试](../core/src/test/kotlin/com/yejing/artvault/LibrarySnapshotTest.kt) · [相似图](../core/src/main/kotlin/com/yejing/artvault/SimilarCore.kt) · [OCR 测试](../app/src/test/java/com/yejing/artvault/OcrCacheTest.kt) · [500 件海报测试](../core/src/test/kotlin/com/yejing/artvault/PosterGeometryTest.kt) |
| 7 · 桌面工作台与工程 | 桌面恢复受阻时撤下旧库，避免跨库写入。多图对账失败回滚整单。图库和相似图均走合并预览与整组撤销。回顾统一主角色分摊，隐藏金额时按件数展示。普通回收站与旧版合并来源分离。CI 增加共享核心、桌面测试和 Lint。 | [桌面状态](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopVaultState.kt) · [桌面测试](../desktop/src/test/kotlin/com/yejing/artvault/desktop/DesktopVaultStateTest.kt) · [回顾](../core/src/main/kotlin/com/yejing/artvault/Review.kt) · [持续集成](../.github/workflows/android.yml) |

## 使用时的边界

- 关闭「同步时自动清理多余文件」时仍可能列出旧导出，例如已改名或已删稿件的旧路径。开关关闭时保留清单外文件，开启后才会把符合条件的清单外文件纳入本次预览。清理会永久删除相册内列出的文件，操作前请看清清单。
- 快速预览按文件存在和长度判断是否需要覆盖，等长内容差异用「深度哈希复核」。已列为覆盖或清理的路径即使在快速模式也会核对摘要。同步并非整个相册的一次原子替换。中止时已写入的副本可能保留，撤回只针对这次新建且未发生变化的文件。
- 桌面端旧合并接口留作兼容。新的两端合并记录均保存在各自设备历史中。旧版合并来源单独查看，清空主动删除不会清掉它们。
- 稿件、实体和相册涉及外部同步进程。应用可以核对写入前后的状态，无法锁住其他设备。确认或恢复被拒时保留现场，等待同步完成再重新加载并核对。不要手动清空未完成日志。

## 验证

在 Windows 上以项目 Gradle Wrapper 运行 `:core:test`、`:app:testDebugUnitTest`、`:desktop:test` 和 `:app:lintDebug`，没有改动原始评审文档。常规测试按最终 XML 报告计数，额外界面用例单独挂载。

| 项目 | 本轮结果 |
| --- | --- |
| 常规测试 | 核心 92、Android 140、桌面 13，共 245 项。无失败、错误或跳过，基线为 177 项。 |
| Android 界面 | Robolectric SDK 35 下 18 项通过。涵盖真实 Root、回顾到详情及海报、两库同 ID、六个设置入口、筛选与选择器、版本编辑、清理提示及长清单。 |
| 桌面界面 | Compose 离屏渲染 4 项通过，涵盖统计、隐藏金额、短窗口合并、体检和回收站。交互与持久化另由桌面状态测试覆盖。 |
| Android Lint | 0 错误、90 警告、1 提示。基线为 1 错误、99 警告、1 提示。移除多余的无障碍绑定权限请求，保留服务本身的绑定权限。未屏蔽整类检查。 |
| Debug APK | `0.3.0`，`com.yejing.artvault.comstore`，仅 `arm64-v8a`。已核对签名、对齐、压缩包完整性、服务声明、测试依赖隔离和同步文件哈希。未制作正式发布包。 |

额外界面用例与合成测量保留在本机 `.tmp/v2-repair/`，不进入常规构建和安装包。初次验收只使用模拟数据。之后单独在手机上做了下述冷启动复测，未进行个人稿件编辑、永久删除或真实同步冲突试验。无障碍授权取字、系统图库索引、双机并发和实际断电恢复仍需设备验收。

## 冷启动跟进 · 2026-12-24

在同一台 Android 12 手机上覆盖安装 Debug，使用原有缓存和相同的图库。每次终止测试版进程，再通过 `am start -W -S` 启动。系统首帧以 `TotalTime` 为准，图库进入组合的时间用首帧加上系统 `Displayed` 到 `GaoCangPerf: shown` 的时间差估算。它不包括所有缩略图解码完成的时间。

| 中位数 | 修复前 4 次 | 修复后 5 次 |
| --- | ---: | ---: |
| 系统首帧 | 672 ms | 664 ms |
| 图库列表进入组合 | 1,601 ms | 1,171 ms |

额外的分段计时显示，原路径串行读取目录属性、复核缓存、再读取档案。每次命中缓存都重复扫描稿件目录。现在 [Activity 创建时](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L118) 即启动首次读取，[VaultStore](../app/src/main/java/com/yejing/artvault/VaultStore.kt) 在恢复检查之后并行加载稿件与实体。完全命中时在解析缓存后核对一次全部正式文件属性。出现变化时只重读未命中行，再复核整个稿件目录。如果恢复改动过数据则绕过缓存。保留写入、回放与清理时的严格校验。

[快照回归](../core/src/test/kotlin/com/yejing/artvault/LibrarySnapshotTest.kt) 新增三个用例，覆盖增删改、异常文件和过期目录信息。追加验证后常规测试合计 248 项。

## 性能抽查

同一台 Windows 电脑上的 JVM 合成样例。搜索使用 301 位画师、300 个标签，每件 1 个版本、4 个标签、2 条关联。连续访问两次后按字符串对象复用计数。关键词无命中，预热 3 次后取 7 次中位数。耗时会随 JIT、缓存和机器负载变化。

| 场景 | 基线或对照 | 修复后 |
| --- | --- | --- |
| 8,194 件，第二遍搜索文本复用 | 0 件 | 8,194 件 |
| 10,000 件，第二遍搜索文本复用 | 0 件 | 10,000 件 |
| 10,000 件，关键词筛选 | 16.73 ms | 0.64 ms |
| 200 件连续写入，累计中间日志序列化量 | 约 10.87 MB | 约 0.13 MB |
| 1,300 件，包含文件属性核验 | 当前实现全量加载与保存 202.82 ms | 单件局部刷新 45.98 ms |

日志数字只累加中间保护记录的文件长度，不含最终历史及文件系统开销。局部刷新仍需枚举来源文件。上述数据不代表手机耗时、真实写盘量或帧率。

## 保留的后续决策

JSON 仍是唯一权威数据源。暂未引入 SQLite / FTS、全库旧格式重写、云端原图下载、自动挑选冲突胜方或桌面端全量复刻手机界面。主页面继续持有必要的 Compose 状态与局部返回处理。按库加载、路由决策、公共选择器、分类卡片和六个设置子页已分离，后续可结合真机数据决定是否继续拆分。
