# 稿仓手机端收尾审计与桌面端交接

## 修复结果 · 2026-12-24

本轮已修复副库文件夹筛选和下方审计发现的问题。**其他电脑仍在运行旧版时，请先换用本轮便携包再写入同一稿库。** 旧程序可能在标星时清掉副库画师，已被旧版清掉的引用无法从现有记录自动推断。

### 筛选与手机端精修位置

| 位置 | 本轮变化 |
| --- | --- |
| [筛选 → 条件 → 文件夹](../app/src/main/java/com/yejing/artvault/browse/FilterSheet.kt#L1035) | 按普通稿件和副库分组，包含内置分类、自建分类和未分类。按 ID 单选包含、多选排除，文件夹较多时支持关键词查找。副库视角优先显示副库分组。 |
| [筛选范围](../app/src/main/java/com/yejing/artvault/browse/FilterSheet.kt#L143) | 在默认展厅中包含副库目录会切到副库，避免只显示星标。稿件与副库之间选择另一类文件夹也会提示切换。明确选择的展厅、参考和全部仍按原范围取交集。排除不切换范围。 |
| [编辑页](../app/src/main/java/com/yejing/artvault/EditScreen.kt#L198) | 有草稿时确认按钮为「保存并转换」，保存与转换同一步撤销。目标不存在或稿件已变化时停止，错误提示紧邻固定保存按钮。 |
| [画师页](../app/src/main/java/com/yejing/artvault/ArtistScreen.kt#L137) | 「不含副库」随当前画师会话保留。合并、删除确认按全部引用计数，删除提示显示合作数和扣除金额，隐藏金额时不展示数字金额。标签删除确认也分列两个库的件数。 |
| [我的](../app/src/main/java/com/yejing/artvault/ProfileScreen.kt#L208) 和 [高级规则](../app/src/main/java/com/yejing/artvault/browse/RuleEditor.kt#L221) | 底栏的点击区留在滚动视口外。旧版「全部标签与出场人数比较」规则保留比较对象切换入口。 |

本机对照图放在 `design/mobile-closeout/`。其中 `subfolder.png`、`findFolder.png`、`split.png` 和 `editError.png` 分别展示文件夹分组、窄屏搜索、合作画师删除确认和错误提示。

### 共享核心与桌面端

- [删合作画师](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L1333) 按删除前的实际份额计算。100 元按 20、30、50 分账时，删除第一位后总价为 80 元，另两位仍为 30、50 元。自动均分的余数按原分配保留，免费稿与未记价保持区别。删除唯一画师只清引用，单人稿原价保留。合并画师仍归并份额。已验证整步撤销和重做。
- [日志](../core/src/main/kotlin/com/yejing/artvault/OperationJournal.kt) 支持命令明确申请回滚。编辑失败、批量实体解析失败、所有目标冲突不再留下新建实体或虚假历史，部分成功保留合法成功项，零引用删除仍可正常完成。
- [类型转换](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L1243) 在各端核对确认时的稿件快照、实际类型与目标目录。单件编辑和 [文件夹扫描](../core/src/main/kotlin/com/yejing/artvault/FolderScanCore.kt#L193) 支持副库的画师与自制，副库不写价格、分账和平台。
- 电脑端导入表单、表格、检查器与批量赋值均支持副库画师。工作区 `dist/GaoCang` 与便携 ZIP 已更新，保留现有 `data`。独立安装的旧副本仍需替换。

### 验收

常规回归为核心 102 项、Android 141 项、桌面 14 项，共 257 项通过。另有 28 项 Android 离屏界面回归通过，含自动滚动后实际点击、320 dp 和 135% 字号下搜索副库分类、编辑转换后撤销等。便携目录的运行时和 JAR 重跑 13 项定向测试，已计入常规用例。Android Lint 为 0 错误、90 警告、1 提示。未在个人稿库或真机执行本轮修改测试。

回归代码见 [核心收尾测试](../core/src/test/kotlin/com/yejing/artvault/MobileCloseoutTest.kt)、[范围测试](../app/src/test/java/com/yejing/artvault/ScopeRegressionTest.kt) 和 [桌面读写测试](../desktop/src/test/kotlin/com/yejing/artvault/desktop/DesktopVaultStateTest.kt)。本机附加日志在 `.tmp/mobile-wrap-audit/fixui2.log` 与 `.tmp/mobile-wrap-audit/fix-release-check.log`。

---

## 修复前的审计基线

以下为当时的复现记录，问题状态与最新行为以上方修复结果为准。旧行号对应修复前工作区。

2026-12-24 · `feat/product-v2` · 对比 `93a4757` 与当前工作区 40 个已修改文件，沿调用链复查共享核心和桌面端写入入口。只做审计和临时验证，保留现有交互与视觉。

**可以启动桌面端跟进。两端使用同一份真实稿库写入前，先解决旧版本清除副库画师的问题。** 手机端优先处理类型转换、失败回滚和删除确认。以下次序按可能造成的数据影响排列。

## 一、先处理写入风险

### 1. 旧核心标星时会清掉副库画师 · 跨版本对照复现

构造一件带有效画师的非稿件，只将星标从关改为开。分别编译检查点和工作区的共享核心运行相同操作。

| 写入端 | 星标 | 原画师 ID |
| --- | --- | --- |
| `93a4757` 的共享核心 | 成功 | 被清空 |
| 当前工作区的共享核心 | 成功 | 保留 |

[桌面端标星](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopVaultState.kt#L1307) 调用 [writeFlag](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L212)，提交时经过 [normalize](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L112)。旧逻辑把所有非稿件的画师归一为空。写回产生的是合法的新 JSON，同步冲突检测未必能发现字段损失。这项结论针对旧代码，未确认用户实际安装的桌面版本。

**交接建议**　先让电脑端使用当前共享核心构建。在测试库完成手机新增副库单人、多人、自制记录 → 电脑标星、改备注、移动归档 → 手机重新打开的往返验证。对比画师 ID、角色、标签、版本 ID 和未知键。旧版本暂时只读，避免直接写入同一真实库。

### 2. 类型转换会丢未保存的表单，也可能清掉确认后才同步来的价格 · 已复现

- **单件。** 在 [编辑页](../app/src/main/java/com/yejing/artvault/EditScreen.kt#L393) 把标题改成「新标题」，直接点「转为非稿件」并确认。界面触发保存完成回调，实际落盘仍为旧标题。普通返回有未保存检查，转换路径直接按 ID 改盘上稿件，随后 [退出编辑](../app/src/main/java/com/yejing/artvault/EditScreen.kt#L612)。丢的是本次输入，撤销转换也找不回草稿。
- **批量。** [确认页](../app/src/main/java/com/yejing/artvault/browse/AssignScreen.kt#L371) 用旧对象统计有价格的件数，[执行时](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L2596) 只传 ID。临时库中先展示无价格的稿，再模拟外部新增 350 元、修订号增加并删除原定目标分类。调用 [转换命令](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L1214) 仍成功，价格被清空，归档指向不存在的 ID。本次实验可撤销恢复 350 元。反向 [转回普通稿件](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L1233) 同样没有核验原类型与目标目录类别。
- **原因。** 提交时的原文比较保护的是命令读取之后的变化。用户看到预览与命令开始之间仍有空档。

**验收**　编辑页有草稿时先保存再转换，或明确让用户选择如何处理。正反向转换都应比对用户确认时的稿件类型、金额、归档和修订，并核对最新文件夹表。变化项留在原页面重新确认。测试包括免费稿、切换目标类型、目标被删和批量部分冲突。

### 3. 保存失败仍可能创建实体和撤销历史 · 已复现

[编辑页](../app/src/main/java/com/yejing/artvault/EditScreen.kt#L462) 现在向日志返回 [EditOutcome](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L288)。[OperationJournal.run](../core/src/main/kotlin/com/yejing/artvault/OperationJournal.kt#L85) 在抛错或收到布尔值 `false` 时回滚。失败结果对象、整数 0 都会进入提交分支。

| 触发方式 | 临时库观察 |
| --- | --- |
| 新画师创建成功，随后因标签表损坏不能保存标签 | 界面收到失败，原稿未变，多出 1 个画师和 1 条历史 |
| 批量先建标签，画师目录里存在不可解析的记录，新画师创建失败 | 0 件修改，多出 1 个标签和 1 条历史 |
| 批量操作前外部修订已变化，所有目标均被拒绝 | 0 件修改，多出 1 个画师、1 个标签和 1 条历史 |

[批量赋值](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L480) 在逐件核验之前解析及创建实体，[调用端](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L1805) 直接返回件数。另一个对照中，把整个画师目录替换成不可读的普通文件会在提交核验时抛错，已有回滚生效，因此并非所有失败都残留实体。

**验收**　让具体命令明确表达是否提交，保留给用户的错误描述。单件失败、实体解析失败、批量全部冲突时，实体文件、内存仓库和五步历史都应保持原状。部分成功时保留合法成功项，避免把所有返回 0 的操作一律判失败，例如删除零引用实体可以成功。

### 4. 删除确认少算受影响的副库记录 · 已复现

[画师页](../app/src/main/java/com/yejing/artvault/ArtistScreen.kt#L131) 将过滤后的 `mine` 用作 [删除确认件数](../app/src/main/java/com/yejing/artvault/ArtistScreen.kt#L566)。仅有 1 件副库作品时，勾选「不含副库」后确认框显示「0 件稿的画师会变成未填」。实际 [删除命令](../core/src/main/kotlin/com/yejing/artvault/EntityCommands.kt#L64) 会改写这 1 件的画师引用。合作稿仍可能保留其他画师，也不应统一说成「变成未填」。

[合并画师](../app/src/main/java/com/yejing/artvault/ArtistScreen.kt#L539) 的目标件数也使用当前可见范围。[标签计数](../app/src/main/java/com/yejing/artvault/TaxonomySummary.kt#L29) 只统计普通稿，[删除标签确认](../app/src/main/java/com/yejing/artvault/TaxonomyScreen.kt#L974) 直接使用这个数。这两处为代码核对。

**验收**　界面筛选只影响浏览。确认时单独计算全部引用，分列普通稿和副库件数。单人稿与合作稿分别说明清空或移除一位画师的影响。

### 5. 删除合作画师可能使分账无法对齐 · 已复现，属于既有问题

总价 100 元，三位画师明确分配 20、30、50 元。删除第一位后，[清引用逻辑](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L1303) 直接移除该画师及其份额。总价仍为 100 元，剩余两位的 [实际份额](../core/src/main/kotlin/com/yejing/artvault/Library.kt#L174) 相加只有 80 元。总支出没有丢，按画师核对时有 20 元无法解释。

**建议**　保留总价，删除前显式说明未分配金额。可要求重新分配，或在回顾中单列未分配差额。不要在未确认时把差额任意记给另一位。多人稿分账与总价不一致还可能触发 [后续合并校验](../core/src/main/kotlin/com/yejing/artvault/MergePlan.kt#L116)。

## 二、手机端交互和功能一致性

| 优先度 | 场景与证据 | 建议验收 |
| --- | --- | --- |
| 高 | [编辑错误提示](../app/src/main/java/com/yejing/artvault/EditScreen.kt#L409) 在可滚区域最下方。顶部修改标题、原稿含失效标签，点固定保存按钮后错误节点已生成但不可见。已复现。 | 在固定操作区显示原因，或将错误滚到可见位置，并保留输入。 |
| 中 | [统一画师](../app/src/main/java/com/yejing/artvault/FolderBatchImport.kt#L557) 选好后，同批普通目录有画师，「制品」目录只有标签。[目录映射建档](../core/src/main/kotlin/com/yejing/artvault/FolderScanCore.kt#L204) 对副库仍丢弃画师和自制标记。画师已复现，自制由代码核对。 | 与手工建档、批量赋值统一。若产品刻意只赋给普通稿，提前写明范围并显示跳过数。 |
| 中 | [画师页过滤](../app/src/main/java/com/yejing/artvault/ArtistScreen.kt#L137) 用局部 remember 保存。使用真实滑页宿主切到编辑层再返回，「不含副库」恢复为未勾选。已复现页面卸载场景。 | 将开关按库和画师 ID 保存在 [Root 持有的会话](../app/src/main/java/com/yejing/artvault/MainActivity.kt#L311) 中，返回后全选范围不应扩大。 |
| 中 | [我的页面](../app/src/main/java/com/yejing/artvault/ProfileScreen.kt#L208) 把全部底部留白放入滚动内容内部。362 × 738 dp 测试窗口下，自动滚到「标签分组与选标联动」，点行中心实际打开了底栏新增菜单。直接调用设置行的语义动作则能打开子页。 | 保留 [现有自适应底距](../app/src/main/java/com/yejing/artvault/ui/component/BottomNav.kt#L101)，把可点击底栏高度及导航栏占位留在滚动视口外。额外内容留白保留在列表内。分别复测手势导航和三键导航。 |
| 低 | [高级筛选](../app/src/main/java/com/yejing/artvault/browse/RuleEditor.kt#L111) 打开旧组合「全部标签数小于出场人数」，旧条件仍有效且能原样保存，但 [比较对象控件](../app/src/main/java/com/yejing/artvault/browse/RuleEditor.kt#L221) 隐藏，无法在当前范围直接改回固定数字。已复现。 | 旧组合保留可见切换入口。新建条件可继续采用现有默认值。 |

## 三、电脑端的第一轮接入

1. **先验证新旧客户端写回。** 旧核心的兼容风险见第 1 项。桌面 [表格](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopTableView.kt#L214) 和 [检查器](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopInspectorPane.kt#L420) 仍隐藏副库画师。旧代码清空 ID 与当前界面不显示是两种不同问题。
2. **统一非稿件字段。** 手机表单已屏蔽非稿件价格和平台，[新建](../core/src/main/kotlin/com/yejing/artvault/VaultImportCore.kt#L186) 与 [批量修改](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L438) 也有限制。直接调用 [单件编辑](../core/src/main/kotlin/com/yejing/artvault/ArtworkCommands.kt#L335) 仍能给非稿件写入 200 元和平台。此项为共享 API 测试，未发现手机正常编辑入口能输入这两个字段。
3. **复用同一组回归样例。** 覆盖两端标星、编辑备注、改分类、文件夹扫描、合并与撤销。保留副库画师、自制以及普通稿 0 元语义，副库仍不计支出。电脑端的多图对账、表格和快捷键可继续保留独立交互。

## 四、验证边界

- 常规回归包括共享核心 96 项、Android 140 项、桌面端 13 项，共 249 项，无失败、错误或跳过。Android Lint 为 0 错误、90 警告、1 提示。`git diff --check` 通过。
- 另用临时目录完成 8 个核心行为检查、25 个 Robolectric SDK 35 界面场景和 2 个跨版本对照。其中部分断言刻意确认缺陷存在，不能计入通过的正常回归数。设置页触摸失败与语义直达分别验证，保留了失败日志和点击前后截图。
- 覆盖正常路径包括下拉菜单禁用与重开、双向转换长列表在 320 dp 和 135% 字号下操作、待改版名、搜索范围、体检预览失效、回收站恢复、相册清单、回顾到海报、同 ID 切库。未发现需要整体退回动效方案的证据。
- 未在个人稿库上测试，没有连接或更新手机，没有出包。离屏测试不能判断真机动画帧率、输入法或各系统的导航栏行为。此次冷启动路径未改，未将此前实测作为本次版本的新结果。
- 本地证据在 `.tmp/mobile-wrap-audit/`。重点看 `check2.log`、`wrap-characterization.log`、`compat-checkpoint.log`、`compat-current.log` 和 `screens/`。临时测试与报告均未加入正式构建。
