# 稿仓 · Windows 桌面端改动清单

本轮按手机端 v2 的数据和筛选规则更新 Windows 工作台。新开图库标签默认进入**展厅**，显示普通稿件和已标星的副库作品。原有多标签、表格、框选、快捷键、订单配对、双图对照和独立置顶参考窗继续保留。

## 从哪里开始

- **按副库文件夹整理**　点击左栏「副库文件夹」里的目录，或在筛选面板选「包含」再选目录。中键可另开标签。普通稿库和副库的「未分类」分开统计。
- **连续补画师**　切到「副库」或选一个副库文件夹，点左栏「待整理」→「待填画师」，单击作品，在右侧检查器点「填画师」。成功保存后，同一选区会转到下一件。多选保留原来的保护逻辑。
- **多件多版入库**　选多张图片后点「分组并逐件填写」。先移动图片，设为新作品或并入上一件。每件首张为主图。可按文件名和尺寸试分，核对后再填资料。沿用上件会带入画师、角色、标签、分类和平台，标题、金额、日期及备注独立保留。原来的批量均摊、整组多版本和追加版本仍可用。
- **核对支出**　从左栏「回顾统计」进入，默认显示最近有收稿的年份。可切换全部年份、单年、单月和日期未记。点击指标、角色或画师可反查作品，从明细打开灯箱时沿用明细中的顺序。
- **保护原图**　灯箱、检查器和置顶窗按版本 ID 跟踪当前版本。复制或拖出提供独立的文件副本。缺少原图时可看已同步的缩略图，复制、另存不会使用缩略图代替原图。

## 界面精修索引

下表列出适合逐页复查的入口。测试时建议同时打开右侧检查器，切换一次深浅主题。

| 界面 | 本轮可见变化 | 主要代码 |
| --- | --- | --- |
| 图库和侧栏 | 展厅、参考、副库、全部四个视角，独立滚动位置。参考包含手动标记和被关联为设定图、公式立绘、服设的作品。新增回顾一级入口 | [图库](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopGridPane.kt) · [侧栏](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopSidebar.kt) |
| 文件夹管理 | 稿库和副库分段切换，封面卡片、未分类、搜索、新建、改名和排序。内置分类沿用原有修改限制 | [分类页](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopTaxonomyViews.kt) |
| 普通筛选与常用组合 | 按画师、曾用名、自制、星标、附属角色、同框、任一、仅所选、标签全含和文件夹包含或排除组合筛选。失效条件需核对 | [筛选控件](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopGalleryControls.kt) · [查询](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopGallery.kt) |
| 高级筛选 | 满足组与排除组分开编号。「查看逻辑」展示命中与去重结果。金额 0 有效，空数字、倒置区间、无效正则和缺失引用会提示补全 | [高级筛选](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopAdvancedFilterDialog.kt) |
| 角色选择、角色档案、画师名录 | 头像网格支持跨世界观搜索、仅看已选和筛选排除。档案展示参考与设定。画师名录可切换是否包含副库 | [角色选择器](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopRolePicker.kt) · [档案与名录](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopTaxonomyViews.kt) |
| 收图 | 图片分组、调序、逐件草稿、复用上件资料和实收明细。重复、失败和未记价分别提示 | [收图工作台](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopImportWorkspace.kt) · [表单](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopDialogs.kt) |
| 多选、检查器与表格 | 右侧检查器以不透明液态玻璃浮层展示，开关或拖动调宽不改变中间画布的列数和图幅。跨视角保留选区并提示范围外件数。窄窗口将部分操作收到「更多」。批量预览新增、覆盖或移除、不变以及分账影响。表头和行一起横向滚动 | [检查器](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopInspectorPane.kt) · [表格](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopTableView.kt) |
| 回顾 | 时间、角色、画师共用筛选期间。支出与付费均价、无偿、未记价、自制、单件最高可回看。隐藏金额后按件数显示并停用账单 CSV | [回顾](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopReview.kt) |
| 灯箱、双图、置顶窗与版本管理 | 版本条、深底工具栏、缩放平移边界、同宽高比切版保持视口。版本草稿提示、同步变化和移入回收站的数量提示 | [灯箱](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopLightbox.kt) · [审稿台](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopReviewStudio.kt) · [版本管理](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopDialogs.kt) |
| 回收站 | 主动删除与旧合并来源分开，显示缩略图、恢复条件及永久删除前的空间和历史影响 | [维护工具](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopToolsViews.kt) |

## 数据与操作边界

- 收稿金额仍使用整数元。无偿稿记录为 0，未记价为空。副库可以有画师、合作画师或自制标记，副库作品不计入回顾支出。补资料时原本未记的收稿日期保持未记。
- 回顾使用[共用统计逻辑](../core/src/main/kotlin/com/yejing/artvault/Review.kt)。付费均价排除无偿和未记价，角色分摊排除附属。合作画师按份额计算。保留所选期间的账单 CSV，只含普通稿件。
- 批量赋值按照确认时的稿件修订号核对。中途发生同步变化会跳过对应作品。仍在原选区时只保留未完成项。覆盖模式取消最后一项勾选不会清空原字段，清空需明确选择。
- 拖入另一类文件夹会先提示类型转换及其影响。普通稿转入副库会清除价格、分账和平台。转回普通稿时价格保持未记。一次跨栏归类可整体撤销。
- 批量标星和标记常用参考不占用撤销历史。主动删除稿件或版本只进回收站。永久删除只处理确认过的记录，重新核验仍在使用的原图，保留共享、无法核实的原图以及旧合并来源。
- 桌面端已移除**角色关系网和海报**的界面与入口。保留手机端功能、同步库中的既有关系数据、作品关联和关联完整性检查。桌面端不新增全库图片导出、手机相册镜像、系统取字、悬浮球或手机手势。

## 同轮手机端补充

在「副库」视角、显式选择副库类型或限定副库文件夹后，打开「筛选 → 待整理」。可整理画师、角色、世界观、归档、标题、版名、时间和标签。副库不提供待记价格。个人页和普通稿件的待整理统计保持原范围。

单选「待填画师」后点作品，先看图，再点详情底部的「填画师」。选择画师或自制后点「保存修改」，自动进入队列里的下一件。取消编辑留在当前作品。多选缺口时按任一缺失条件筛选，单件仍有其他所选缺口时继续留在队列。

相关入口见[筛选面板](../app/src/main/java/com/yejing/artvault/browse/FilterSheet.kt)、[详情](../app/src/main/java/com/yejing/artvault/DetailScreen.kt)、[副库文件夹](../app/src/main/java/com/yejing/artvault/FolderScreen.kt)与[接续逻辑](../app/src/main/java/com/yejing/artvault/GapQueue.kt)。
