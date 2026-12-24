# 稿仓 v2 架构复核与修复顺序

评审基线为 `feat/product-v2` 的 `7aad89a`，2026-12-23。对照 [架构盘点原稿](architecture-review-v2.md)，核对 Android、桌面端和共享核心的调用链。原稿的三模块主代码规模与本地统计一致。真实库规模沿用原稿，验证使用临时目录和合成数据。

**发版前优先解决会误写、误删或让恢复失效的问题。** 最值得先做的公共能力，是让调用方知道「哪些文件已可靠读到，哪些有冲突，哪些无法核验」。当前浏览可以跳过坏记录，部分维护命令也把这份不完整的结果当成删除依据。把页面拆小、给查询加索引，都无法消除这处风险。

## 一、原稿中的建议怎么取舍

| 议题 | 判断 | 近期动作 |
| --- | --- | --- |
| Syncthing 冲突检测 | 提到发版前，扩展到所有写入入口 | 区分正式记录、冲突副本和无法解析的记录。先区分文件用途并阻止危险写入，再做提示和差异查看。 |
| 下线旧版本页 | 暂缓删除 | 「待改版名」仍走旧外壳。先迁移这条入口，保留两处共用的编辑器。 |
| 抽出 Store / Router | 方向合理，分步提取 | 优先统一查询范围、写入结果、详情来源和返回顺序。沿用现有的路由快照及页面局部状态。 |
| 公共组件与大文件 | 以降低改动成本为目标 | 优先拆设置子页与选择器。单纯移动文件并不改变 Compose 的状态读取位置，不能据此承诺减少重组。 |
| 实体串行写 | 提前，补上旧快照检测 | 实例锁挡不住两个仓库对象先后写入，也挡不住同步进程替换文件。按库检验旧内容并串行提交。 |
| 拆实体单文件 | 暂时保留现状 | 先补冲突识别、按 ID 对比和恢复。分组、角色顺序及关系跨文件后，原本一次原子替换会变成多文件一致性问题。 |
| 内存索引与 SQLite | 先做小范围内存索引 | 修搜索缓存、重复汇总和全量缓存重写。是否引入数据库由设备实测、查询语义和维护成本决定。 |
| 引擎复用 | 按复用收益排序 | 优先统一相似图分组和镜像计划。海报先分离几何、取图与文字测量，再决定桌面端共用范围。 |
| 历史格式规整 | 暂缓整库重写 | `artist_ids` 和 `artist_prices` 仍承载合作稿，不能按废弃键处理。优先做只读盘点，遇到明确旧格式再做可预览的转换。 |
| 桌面端定位 | 以批量管理、核对、维护为主 | 对齐恢复、合并、统计和筛选契约。独立保留多标签页、框选、表格、账单和大屏工作流。 |
| 按需原图 | 在 cloud 分支演进 | 先统一「原图可用、只有缩略图、不可读取」的结果和界面反馈。下载状态、重试和离线策略有提供方时再落实。 |

## 二、建议作为发版条件的四组问题

下文的「已复现」表示在该提交上运行过最小用例，描述的是当前行为。标为「代码核对」的结论来自源代码及调用链。涉及界面手势、磁盘断电或真实双机同步的部分仍需设备验证。

### 1. 冲突副本可以覆盖正式稿件

**已复现。** 临时库中 `work.json` 和 `work.sync-conflict-20261223-101010-DEV1234.json` 的内部 ID 相同，标题不同，只有副本含标签 T。加载得到两条同 ID 记录。调用 `stripRef(root, "tag_ids", "T")` 后，正式文件标题变成了副本标题。这条路径会由删除标签触发。

- [Library.kt#L347](../core/src/main/kotlin/com/yejing/artvault/Library.kt#L347) 与 [Entities.kt#L175](../core/src/main/kotlin/com/yejing/artvault/Entities.kt#L175) 直接枚举 JSON。画师目录也会读入副本。不同页面若分别用 `firstOrNull`、`associateBy`、`distinctBy`，同一个 ID 可能显示不同版本。
- [ArtworkCommands.kt#L1303](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L1303) 根据枚举到的文件读内容，随后按内部 ID 提交。`origText` 在 [同文件 L146–175](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L146) 用于判断内容是否变化，不能证明目标文件仍是刚才读到的那份。画师移除、标签改挂、入链改写也要检查。
- [VaultRecords.kt#L56](../core/src/main/kotlin/com/yejing/artvault/VaultRecords.kt#L56) 对原图回收采取更严格的核验。实验中该副本使 `protectedBlobs` 返回未知，清理被阻止。这个保护必须保留，否则副本独有的原图会失去保护。

**修复与验收**　建立按目录类型区分的文件枚举规则。正式稿件校验路径、文件名、内部 ID 与唯一性。冲突副本保留在原处，仅进入诊断清单。无法确认引用时，继续暂停相关合并、清理和批量改写。源文件名与提交目标必须一致，即使冲突检测尚未运行也不能跨文件写入。覆盖 `meta/artworks`、`meta/artists`、实体表、筛选预设、镜像清单及回收记录，注意回收站合法的时间戳后缀。修复后重跑上述用例，两个标题与副本原文均应保持，普通浏览只显示正式稿。

[Syncthing 官方冲突说明](https://docs.syncthing.net/users/syncing.html#conflicting-changes) 明确冲突副本会继续同步。文件时间不能判断哪一端内容更值得保留。首版可只展示路径、涉及时点及字段差异，保留两份原件，不自动选择较新者。

### 2. 读失败会被当成空表或实体消失

**已复现。** 给 `folders.json` 写入无法解析的内容，再执行两端启动使用的 `FolderBook.load(...).ensureSystem()`。原文件被重写成仅含「制品、捏人、表格」的表。另一次测试中，先取得旧稿件和标签快照，再模拟外部新增标签、新稿 B、稿 A 引用该标签并关联 B。使用旧快照调用清理，A 的两个有效引用都被移除。

- [Folders.kt#L201](../core/src/main/kotlin/com/yejing/artvault/Folders.kt#L201) 解析异常和字段缺失都可得到空列表，[L73–109](../core/src/main/kotlin/com/yejing/artvault/Folders.kt#L73) 会根据该列表补系统分类并写盘。手机端[启动与局部刷新](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L154)及[桌面端启动](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopVaultState.kt#L944)都会调用。标签表、分类表及筛选预设也需要区分缺失、损坏与只读降级。
- [DoctorCore.kt#L256](../core/src/main/kotlin/com/yejing/artvault/DoctorCore.kt#L256) 用传入的旧集合决定哪些 ID 有效，再读取最新稿件执行删改。手机端[确认文字](../app/src/main/java/com/yejing/artvault/Doctor.kt#L557)只列出实体引用，实际还会删关联、改标签分组适用角色。
- [桌面端加载](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopVaultState.kt#L944) 调用 `recover` 后没有像 [Android 加载](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L129) 那样检查 `isBlocked`，也没有在恢复发生后主动绕开缓存。损坏日志实验中，`isBlocked == true` 时仍可由 `ensureSystem` 写出文件夹表。这里复现的是底层调用序列，未运行桌面窗口。

**修复与验收**　首次建库才初始化缺失表。已有文件解析失败、结构不完整、目录不可读或恢复受阻时保留原文，展示原因，禁用依赖这些来源的修改。清理前做严格的实时核验，按受影响记录展示差异，执行时对比预览前提，发生变化就重新预览。恢复受阻时两端均不得迁移、补表或清理。测试包括空库、坏表、合法空表、暂未同步完成和预览后外部新增。

### 3. 相册预览与确认实际执行的删除集合不一致

**已复现，范围是相册镜像文件。** 使用 Android 单元测试的替代 Context 和真实临时文件系统，未调用真实设备相册。

| 场景 | 观察结果 |
| --- | --- |
| 清单指向一张存在的导出图，唯一稿件读取失败，关闭「自动清理多余文件」 | 导出图被删，返回 `removed=1, failed=0`。关闭开关仍会清理清单中不再需要的旧文件。 |
| 开启自动清理，预览清理 0 个，确认前在相册目录放入一张新文件 | 新文件也被删。该开关允许清理多余文件，实际删除范围仍应与本次确认一致。 |
| 清单所指的文件暂时缺失，只做预览 | `dryRun` 已把该条目从清单移除。 |

[预览入口](../app/src/main/java/com/yejing/artvault/MirrorScreens.kt#L414) 和 [确认入口](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L2671) 分别读取容错稿件列表。确认只传开关和覆盖路径。[Mirror.kt#L636](../app/src/main/java/com/yejing/artvault/Mirror.kt#L636) 预览时对账写盘，[L779–886](../app/src/main/java/com/yejing/artvault/Mirror.kt#L779) 确认时重新规划和遍历删除。已有的缺原图检查只保护已进入计划的版本。

**修复与验收**　预览只读，生成带来源校验信息的新增、覆盖、删除清单。确认后仅处理被预览过且状态未变化的路径。来源有坏记录、清单异常、写入失败或文件发生变化时停止清理并报告差异。合法的全部禁用仍可经明确预览清理。优先保护正式原图、其他目录及未经确认的新文件。覆盖相同长度但内容变化、部分复制失败、取消、路径改名和清单写入失败。

### 4. 多文件操作有局部成功、错记撤销和保护记录写入失败

**已复现。** 以下为不同触发条件，不能仅靠给所有文件写入加一把锁解决。

| 实验 | 现状 | 建议 |
| --- | --- | --- |
| 两份 `TagBook` 从相同空表加载，依次新增甲、乙 | 两次都返回 ID，重载只剩乙 | 同一库使用同一个写入协调器，提交前校验读取时的内容。检测到旧快照时重载或提示冲突。 |
| 先读旧稿，再标星，再用旧快照改参考标记 | 两次写入都成功，最终只保留参考，`rev` 仍是 2 | 让读取、校验、改指定字段、提交处于同一临界区。编辑表单另外校验起始修订及内容。 |
| A 改名正在录制，独立协程标星 B，随后撤销 A | 日志包含 A 和 B，B 的星标也消失 | 将记录器限定到本次命令。独立的标星、参考和维护操作不能被别的录制捕获。 |
| 录制开始后模拟日志目录无法写入 | 业务提交返回成功，提交中间没有可用保护记录 | 关键多文件写入前先保存可核验的计划，日志失败必须中止。该测试未模拟断电。 |
| 删除标签时一件引用它的稿件读取失败 | 标签被删，返回清理 0 件，坏文件仍含旧 ID | 预先核验引用和目标，任何不可判定的记录阻止该操作。区分无引用、失败与部分成功。 |
| 双向关联的对端已经不存在 | 正向写入 1 件并留下悬空链接，界面会把正数当成功 | 先核对两端及旧值，使用可恢复计划，或明确返回未完成的边并允许补齐。 |

具体依据见 [实体命令](../core/src/main/kotlin/com/yejing/artvault/EntityCommands.kt#L18)、[稿件标记](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L188)、[详情页独立标记动作](../app/src/main/java/com/yejing/artvault/DetailScreen.kt#L424)、[普通操作记录](../core/src/main/kotlin/com/yejing/artvault/OperationJournal.kt#L149)、[原子写后的录制](../core/src/main/kotlin/com/yejing/artvault/AtomicIo.kt#L121) 和 [双向关联结果](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L1822)。

`OperationJournal.run` 当前在抛异常时回滚，返回 `false` 或部分成功数会正常提交。`flush` 在业务文件替换之后才执行，且未检查返回值。已有[手机合并与回放](../core/src/main/kotlin/com/yejing/artvault/OperationJournal.kt#L313)先保存完整计划并核验，可借用其思路。保留删除与历史分离、五步历史、原文回滚和未知字段。外部同步不受进程内锁约束，仍需重新核对盘上内容。

## 三、前端与产品行为

### 1. 发版前修复搜索、视角、预设的结果不一致

| 情况 | 已复现的行为 | 预期 |
| --- | --- | --- |
| 普通稿 A 与副库 B 都标星，副库视角下预览「仅星标」 | 搜索命中 A，应用后命中 B，数量都是 1 | 保持相同来源和条件时，两处返回同一组有序 ID。 |
| 在展厅选「仅稿件」保存为组合，重开组合仓库 | `explicitKind` 从 true 变为 false，单条件组合被判为空。直接按展厅视角应用时，从 1 件变成 2 件 | 明确选择「稿件」和「跟随当前视角」必须可区分，保存及重载后结果一致。 |
| 没有任何附属角色的库，仍带「包含任意附属」条件 | 唯一一件无角色稿也命中 | 正向条件命中 0 件，或明确提示条件已不可用。 |

[搜索预览](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L2538) 直接调用 `draft.results`，[应用后](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L777) 先走 `resolveHomeSourceAndFilter`。搜索页[手选类型](../app/src/main/java/com/yejing/artvault/browse/SearchScreen.kt#L450) 只改 `kind`。[组合编解码](../core/src/main/kotlin/com/yejing/artvault/FilterPresets.kt#L138) 没有保存显式位，[快捷组合](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L821) 会过滤空条件。[筛选抽屉](../app/src/main/java/com/yejing/artvault/browse/FilterSheet.kt#L303) 又会根据默认类型差异重推用户意图，因此不同入口的表现可以不同。[附属条件](../core/src/main/kotlin/com/yejing/artvault/Filter.kt#L380) 在附属集合为空时跳过了正向过滤。

**建议**　把视角、批次、显式类型、筛选、色卡和排序放在同一次查询解析中。[现有范围函数](../app/src/main/java/com/yejing/artvault/MainRouting.kt#L165) 可直接演进。统一预览、计数、应用、详情顺序与图库海报来源。旧预设缺字段时沿用旧规则，新预设明确保存选择。对四视角、默认和手选类型、清空、重开、组合、批次分别比较 ID 列表。已有 [MainRoutingTest](../app/src/test/java/com/yejing/artvault/MainRoutingTest.kt) 只覆盖了部分范围解析。

### 2. 版本管理仍有活动入口，回顾也可能受图库待整理影响

**代码核对。** [待整理入口](../app/src/main/java/com/yejing/artvault/browse/WorkflowControls.kt#L39) → [待改版名判定](../core/src/main/kotlin/com/yejing/artvault/Filter.kt#L213) → [详情「补资料」动作](../app/src/main/java/com/yejing/artvault/DetailScreen.kt#L583) → [设置 versionOf](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L2506) → [独立版本页](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L1857)。[VersionScreen.kt#L80](../app/src/main/java/com/yejing/artvault/VersionScreen.kt#L80) 的 `VersionEditor` 还被[页内版本模式](../app/src/main/java/com/yejing/artvault/DetailArtPage.kt#L317)直接调用。

迁移时让「待改版名」对当前稿件按 ID 打开页内版本模式，验证改名后稿件移出队列、末件补完、切版、取消、返回和删除版本只进回收站。再删除无调用的参数转发、`versionOf` 和独立外壳，保留 `VersionEditor`。

另外，[Root L791–793](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L791) 在回顾中停用了图库队列，但 [L2501](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L2501) 仍按 `dIdx` 和演示状态传入 `filter.gaps`。回顾详情用自定义列表时 `dIdx` 同样可有效。建议只给来源确属「图库待整理」的详情传缺口。用「图库留待改版名 → 切回顾 → 打开同一张多版本稿」做界面回归。

### 3. 回顾多选的批量结果送到了图库

**代码核对，界面表现待实机验证。** [回顾发起赋值](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L1491) 标记为 `BatchSource.Library`。成功 ID 经 [Root L757–762](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L757) 送到 [BrowseScreen](../app/src/main/java/com/yejing/artvault/browse/BrowseScreen.kt#L267)。[回顾网格](../app/src/main/java/com/yejing/artvault/StatsScreen.kt#L499) 只对仍在列表里的稿件做选择同步。修改备注后稿件仍在当前范围，成功项可能留在选择中，部分失败也可能无法只保留失败项。

增加回顾来源和本次操作 ID，原页面消费对应结果。验证全成功、部分冲突、取消重试、跨年改日期、详情返回。不要在赋值完成时无条件清空所有页面的选择。

### 4. 海报有两种顺序，应明确手动排序的优先级

**已复现，属于体验取舍。** [智能补空算法](../app/src/main/java/com/yejing/artvault/PosterLayout.kt#L191) 在两列完整留白、高宽比依次为 1.2、0.38、1.1 时，会把第三张提到第二张前面，形成第一排 A、C，下一排 B。三张都在，页内索引连续。关闭分月时还允许跨月前瞻。

保留自动补空的价值。建议用户手动拖动后优先尊重手排，或提供「严格顺序」选项。测试应分别验证不丢图、点图命中正确 ID、月内边界和手排顺序。无需因这个取舍直接回退当前布局。

## 四、其他值得修复的业务问题

| 优先度 | 证据和影响 | 修复与验收 |
| --- | --- | --- |
| 发版前 | **已复现**　[单件编辑](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L293) 在标签与画师文件无法创建时仍返回成功，标题已改，两种引用都为空。画师解析会 [跳过失败项](../core/src/main/kotlin/com/yejing/artvault/VaultImportCore.kt#L44)，[分组收图](../app/src/main/java/com/yejing/artvault/Import.kt#L273) 对画师有检查，标签仍可跳过。 | 按 [批量赋值已有处理](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L451) 先解析全部必要实体，缺失时保留表单和旧引用。明确区分主动清空、实体找不到、创建失败。 |
| 发版前 | **已复现**　[合并画师](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L1250) 时，总价 100 元，A 明确 20，B、C 自动各 40。把 A 并到 B 后结果是 B 20、C 80。 | 用合并前的 [实际份额](../core/src/main/kotlin/com/yejing/artvault/Library.kt#L172) 按新 ID 聚合，应为 B 60、C 40。补全自动均分、部分指定、0 元、未记价、整数余数和撤销测试。 |
| 发版前 | **已复现**　[删角色](../core/src/main/kotlin/com/yejing/artvault/Taxonomy.kt#L291) 后撤销，角色和头像路径恢复，头像文件已丢。[手机](../app/src/main/java/com/yejing/artvault/RoleScreen.kt#L946)和[桌面](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopVaultState.kt#L1638)都把该动作记入实体历史。 | 头像也需可恢复，或延迟到相关历史不可再回放时才回收。撤销须核对原文件内容，重做不能删除外部后来更新的头像。 |
| 发版前 | **代码核对**　[头像覆盖](../app/src/main/java/com/yejing/artvault/ui/component/AvatarCrop.kt#L376) 先删旧文件再替换。[缩略图](../app/src/main/java/com/yejing/artvault/Import.kt#L63) 首次重命名失败后也会删旧文件。两处都漏查压缩返回值。 | 唯一临时文件、压缩结果检查、成功后用 [replaceFileAtomic](../core/src/main/kotlin/com/yejing/artvault/AtomicIo.kt#L37) 替换。失败时原文件字节不变。 |
| 下一轮 | **已复现**　先删稿，再删除其标签，最后 [恢复整槽](../core/src/main/kotlin/com/yejing/artvault/Trash.kt#L206)，会重新带回失效 ID。恢复后删除回收快照的返回值也未检查。 | 保留回收原文，恢复前列出缺失实体，明确保留待修或经确认移除。恢复成功但快照未清掉时单独提示。 |
| 下一轮 | **已复现**　[CSV 导出](../core/src/main/kotlin/com/yejing/artvault/DoctorCore.kt#L469) 目标不可写时仍正常返回不存在的文件。[手机](../app/src/main/java/com/yejing/artvault/ProfileScreen.kt#L1323)和[桌面](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopToolsViews.kt#L110)均按成功处理。 | 检查写入结果。失败时返回明确原因，保留旧文件，不显示「已导出」或打开目标。 |
| 下一轮 | **代码核对**　[桌面多图对账](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopVaultState.kt#L644) 某件失败只设置 `allOk=false`，已成功的写入会提交，失败分支没有主动刷新。 | 选择整单回滚，或展示成功和失败的稿件并只重试未成功项。避免重复记账。对账金额必须保留 0 和 null 的区别。 |
| 下一轮 | **代码核对**　[OCR](../app/src/main/java/com/yejing/artvault/VisionOcr.kt#L109) 把识别异常、解码失败和确实没有文字都记为已索引空串。只有缩略图时的结果在原图到达后也可能一直沿用。 | 区分识别成功、空结果、待重试、缩略图来源。取消向上传递。失败项可单独重试，原图出现后只升级受影响项。 |
| 下一轮 | **代码核对**　[桌面账本](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopToolsViews.kt#L87) 遍历全部角色，只有附属角色的稿件会触发旧 `shareFor` 兜底。隐藏金额后仍按支出选角色榜前 12 名，图表还区分有无支出。 | 共享 `ReviewBook`，先排除附属，再分摊。隐藏时切换按件数的排名和图形。桌面「含 0 元件均」已有明确标签，与手机「付费均价」可以并存。 |

## 五、性能证据与索引决策

### 先修搜索缓存的突变

本机 Windows JVM、合成 301 位画师和 300 个标签，每件 1 个版本、4 个标签、2 条关联，收稿月份随机。以相同对象按固定顺序重复访问搜索文本，按字符串引用复用数检查命中。搜索词无命中，未调用 OCR。下表来自同一轮，常规项目预热 3 次并取 7 次中位数，快照预热 1 次并取 5 次中位数。快照测量使用独立空稿件目录提供目录戳，快照列仅反映单文件序列化、文件读写和解析成本，未包括真实库目录枚举、图片解码与界面绘制。数值用于定位优先级，不能当成手机帧耗时。

| 稿件 | 第二遍复用 | 关键词筛选 ms | ReviewIndex 构建 ms | 快照保存 ms | 快照读回 ms |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1,300 | 1,300 | 0.24 | 1.09 | 26.6 | 70.2 |
| 5,000 | 5,000 | 2.08 | 3.37 | 91.4 | 274.8 |
| 8,192 | 8,192 | 0.85 | 5.87 | 未测 | 未测 |
| 8,194 | 0 | 15.26 | 5.40 | 未测 | 未测 |
| 10,000 | 0 | 16.73 | 5.89 | 143.0 | 452.9 |

[VaultNames.searchText](../core/src/main/kotlin/com/yejing/artvault/Entities.kt#L517) 在未命中且表长大于 8192 时清空全部内容。顺序扫 8194 件时，末尾刚清完，下一遍又会在复用前清空。另一轮相同测试中，8194 件耗时 30.20 ms，复用数仍为零。JIT 与机器负载会影响绝对时间。应关注能重复出现的复用失效。

建议绑定到一次库快照，按 ID 保存搜索文本，区分稿件变化与依赖的画师、标签、角色改名。替换快照时移除已失效项。只把清空阈值改大，会把同一问题推迟。另一个现状是 [Root 用 remember(s0) 重建 VaultNames](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L743)，局部刷新也可能丢掉整份文本缓存。将计算挪到后台时，避免多个线程共同修改同一份 `IdentityHashMap`。

### 优先处理写入放大和刷新正确性

- **缓存可能记录一份不完整的库。** 已复现读取 A 后外部新增 B，再拿旧列表调用 [LibraryCache.save](../core/src/main/kotlin/com/yejing/artvault/Library.kt#L411)，磁盘 2 件，`tryLoad` 命中 1 件。目录时间与数量在保存时重新取得，读回未核对样本完整性。手机[回前台](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L664)也只看稿件目录，实体表单独变化可能漏掉。桌面 [VaultWatcher](../desktop/src/main/kotlin/com/yejing/artvault/desktop/VaultWatcher.kt#L77) 在本机写入后 800 ms 内可能忽略其他来源的变化。
- **局部刷新仍写整库。** [手机端](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L177)和[桌面端](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopVaultState.kt#L993) 读少量变更后都会保存全量。建议扫描前后核验来源，按库和加载代次发布，标明成功读取、确定删除与读取失败。局部修改只更新可证实的记录，缓存可延后合并写，旧任务不得覆盖新结果。缓存异常应能丢弃重建。
- **普通操作日志反复序列化全部变化。** 在临时库连续修改最小稿件，逐次累加 [flush](../core/src/main/kotlin/com/yejing/artvault/OperationJournal.kt#L165) 生成的日志长度。50、100、200 件分别约 0.69、2.72、10.87 MB，200 件最后一份仅约 108 KB。这是序列化字节量，未计文件系统开销。优先让大批量命令一次生成并持久化可核验的计划，或分段记录。不要通过延迟保护记录换速度。
- **相似图比普通线性筛选更需要离开主线程。** 两端在组合期间分组，[Android](../app/src/main/java/com/yejing/artvault/SimilarDetector.kt#L493) 与 [桌面](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopToolsViews.kt#L311) 都在 `remember` 中调用。按 [现有循环](../core/src/main/kotlin/com/yejing/artvault/SimilarCore.kt#L111)，若 1 万张都通过退化过滤，会枚举 49,995,000 对，比例筛选在内层，80 组上限在最后。先后台执行、支持取消、只发布最新阈值结果。忽略分组只需过滤现有结果，注意先截断再过滤会遮住后面的组。

### 什么时候需要 SQLite

1. 先让一个只读快照提供 `byId`、目标 ID 到反向边的映射、参考链接计数、实体 ID 到名字的映射。详情已经有 [byId 和角色计数](../app/src/main/java/com/yejing/artvault/DetailScreen.kt#L266)，反链仍逐页扫。[关联页](../app/src/main/java/com/yejing/artvault/LinksScreen.kt#L722) 也在做类似工作。回顾入口与 [Root 的海报计数](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L1597) 重复构造 `ReviewIndex` 和 `ReviewBook`，先共享这份结果。
2. 在常用真机上分别测 1300、5000、10000 件的冷开、连续输入、点星标到界面刷新、详情连续翻页、切换相似阈值。记录中位数、较慢的 5% 请求、内存和掉帧。只有命中 ID 集合读取可近似常数时间，结果交并、展开、排序、别名匹配和高级规则仍有成本。
3. 当前无需整套倒排索引。若快照解析、增量失效和内存成本仍主导冷开，再试可重建的设备本地 SQLite。若主要瓶颈是 OCR 文本和关键词搜索，再用真实中文、短词、子串、别名与多词 AND 测 FTS 和现有 `contains` 的结果等价性。件数本身不足以决定选型。JSON 保持唯一权威数据源。

## 六、建议的拆分边界与实施顺序

| 所在位置 | 保留或接管的职责 | 第一批验证 |
| --- | --- | --- |
| 纯 Kotlin 的导航决策 | 当前 Tab、覆盖层、详情来源、目标 ID、队列和批量结果的归属。输入事件，返回新状态与要执行的动作。 | 回顾进详情、待整理补版名、媒体选择器、二级页多选、编辑返回、遮罩吞返回。 |
| Compose 页面和 Root | 页面内输入、焦点、手势、动画、滑动控制器。跨页面位置和版本按 ID 保存在对应会话。 | 局部弹窗先关、全屏空白不穿透、返回一次只退出一层，切库不沿用旧会话。 |
| 按库管理的状态容器 | 加载代次、只读快照、串行消费刷新、按来源分发批量结果、写入进度及错误。 | A 库慢刷新结束时已切到 B 库，旧结果不可发布。频繁点星标时不漏刷新。 |
| core 命令与恢复 | 文件分类、写前核验、实体解析、提交与回滚、恢复门禁。端侧适配器处理 Android 权限、相册与图像解码。 | 实体更新失败、外部同步插入、部分写入与重启恢复，核对文件与未知键。 |

**先统一决策，再迁移状态。** [MainActivity 的 Root](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L288) 负责多种页面状态与命令调度，文件总计 3683 行，33 处显式 `withContext(Dispatchers.IO)`。 [MainRouting.kt](../app/src/main/java/com/yejing/artvault/MainRouting.kt) 已有 `OverlaySnap`、`MediaMode` 和范围函数。可以先让 [fullOverlayOpen](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L840)、[fullScreenSnap](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L1750) 和根部返回决策读取同一份状态。当前 `showSimilar` 只在后者出现，独立的 `folderView` 又有自己的覆盖层。先区分独立层和互斥层，避免把所有布尔值机械搬进一个巨大对象。

保留必要的局部 `BackHandler` 及其注册时机，让它们消费页面本地事件或交给同一套决策。`StatsScreen` 已在一级 Tab 关闭自身普通返回处理，多选态有独立处理。不要为了只有一个回调而拆掉这些保护。耗时任务与界面高频状态分离，组件只订阅所需切片。先从现有 [tick 顺序消费循环](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L566) 提取按库加载与刷新，再考虑是否需要 ViewModel。

**页面拆分从职责清晰的部分开始。** [ProfileSub](../app/src/main/java/com/yejing/artvault/ProfileScreen.kt#L2013) 已定义六个子页。先拆相册与维护，保留共享页面外壳和原持有者。分类页先集中计算世界观和文件夹计数，再分离各页。`Suggestions.kt` 按选择器拆文件，保留已验证的弹层、退场和焦点处理。

**引擎下沉按实际重复程度推进。** 桌面已用 [SimilarCore](../core/src/main/kotlin/com/yejing/artvault/SimilarCore.kt#L13)，手机仍维护 [独立实现](../app/src/main/java/com/yejing/artvault/SimilarDetector.kt#L87)。先用相同指纹做双端等价测试，再统一聚类。镜像优先抽只读计划和执行前置条件。`PosterLayout.kt` 虽只导入数学库，仍依赖 Android 模块中声明的 `PosterStyle`，迁移时要一起划清类型边界。保留文字测量回调与平台渲染器。不要把 Android 解码、权限或 MediaStore 搬到 core。

**桌面先补保障。** [现有桌面合并](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopVaultState.kt#L1287) 使用旧路径。[旧路径失败分支](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L859) 即便还原写入未全部成功也可能提示「已全部还原」。[桌面回收站](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopToolsViews.kt#L1161) 读取包含旧合并来源的 `list()` 并提供直接彻底删除，手机已按主动删除与合并来源分开。建议先区分来源并统一恢复门禁、预览核验、失败反馈与合并历史，再评估是否移植手机海报编辑器。桌面多图对账、快捷键和批量建库可独立优化。

**工程上的小修。**

- [AndroidManifest.xml#L15](../app/src/main/AndroidManifest.xml#L15) 的 `uses-permission BIND_ACCESSIBILITY_SERVICE` 触发唯一 Lint 错误。建议只移除这条多余请求，保留 [服务自身的绑定权限](../app/src/main/AndroidManifest.xml#L49)，验收系统页面启用与取字。不要屏蔽整类检查。
- 优先验证 [图库回顶](../app/src/main/java/com/yejing/artvault/browse/BrowseScreen.kt#L840)、[文件夹回顶](../app/src/main/java/com/yejing/artvault/FolderScreen.kt#L382) 和 [滚动条](../app/src/main/java/com/yejing/artvault/ui/component/GridScrollBar.kt#L174) 的高频状态读取。阈值显示用派生布尔值，连续位置就近在布局或绘制阶段读取。用帧数据判断改善。
- [当前 CI](../.github/workflows/android.yml) 执行 Android 单元测试和构建。加入 `:core:test`、`:desktop:test`，修现有错误后加入 Lint。保留独立的正常回归与故障注入用例。
- [newId()](../core/src/main/kotlin/com/yejing/artvault/Taxonomy.kt#L62) 使用毫秒时间的 36 进制加三位随机后缀，[手机导入](../app/src/main/java/com/yejing/artvault/Import.kt#L288) 直接调用。它与文档中的标准 ULID 描述不一致。校验现有库时不能突然强制 26 位。新建应检查目标未被占用并在冲突时重新生成，不批量重命名存量 ID。

### 推荐交付顺序

1. **第一批只解决读写安全。** 先用临时库固化冲突副本、坏表、恢复受阻、清理误判和相册预览变化。统一读取状态和写前检查，两端同时遵守。
2. **第二批修复可见错误。** 处理跨文件失败反馈、撤销边界、画师份额、编辑漏字段、搜索范围与预设。迁移「待改版名」前先保留旧外壳。
3. **第三批按证据减负。** 解决搜索缓存突变、日志写入放大、重复回顾汇总和相似图主线程计算，再分拆 Root 和设置页。SQLite、全量历史迁移、云端取图和桌面 UI 全面对齐单独决策。

## 七、验证范围

- 使用项目原有配置运行 `:core:test`、`:app:testDebugUnitTest`、`:desktop:test`，分别为 48、122、7 项，共 177 项通过，无失败及跳过。`:app:lintDebug` 单独未通过，报告为 1 个错误、99 个警告、1 条提示。
- 另以临时 Gradle 初始化脚本挂载 27 项特征检查和测量，包括 14 项核心行为、7 项恢复与规模检查、6 项 Android 模块 JVM 检查。这些检查用于确认现状，部分断言刻意验证错误能够重现。修复后应将其改写为预期行为断言。
- 未访问个人稿库，未连接真机或真实双机同步，未模拟实际断电。相册测试仅核对临时文件及计划行为，桌面端以核心命令和代码核对为主。设备交互、性能上限、实际权限及跨机同步仍需单独验收。未修改业务代码、构建配置或原始评审稿。
