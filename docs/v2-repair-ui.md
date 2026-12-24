# 稿仓 v2 修复后的界面精修清单

2026-12-24 · 基于 `7aad89a` · [修复与验收记录](v2-repair-record.md)

**建议先看相册同步、体检与恢复、名称输入面板，以及桌面端合并。** 这些地方增加了可见的确认步骤、清单或输入控件。其余大部分改动沿用原界面，重点是使用时的数据和返回行为。

本机离线对照页在 `design/v2-repair/index.html`，共 13 组、26 张渲染图。点图片可看原尺寸，左右键切换。每组编号与下表对应。按项目约定，`design/` 只留本地。截图取自临时库和内置演示稿件，系统弹窗单独渲染。动画、输入法、系统导航栏及真机字体仍需在手机上看。

## Android · 有可见变化

| 图组 | 从哪里进入 | 变化与精修重点 | 代码 |
| --- | --- | --- | --- |
| 01 | 展厅 → 搜索 / 高级筛选 → 条件 | 搜索范围下拉可选「跟随图库」。从参考视角进入时，条件页显示「参考、展厅、稿件、副库、全部」。重点看 320 dp、字号 135% 时的五段标签、当前选中项和底部件数。 | [范围下拉](../app/src/main/java/com/yejing/artvault/browse/SearchScreen.kt#L430) · [范围分段](../app/src/main/java/com/yejing/artvault/browse/FilterSheet.kt#L966) · [已选条件](../app/src/main/java/com/yejing/artvault/browse/CriteriaStrip.kt#L24) |
| 02 | 展厅 → 待整理 → 待改版名 → 详情 → 补资料 | 直接进入当前稿件的页内版本模式。改名使用底部面板，完成后回到待整理流程。看主图标记、长版名和键盘避让。 | [入口](../app/src/main/java/com/yejing/artvault/DetailScreen.kt#L243) · [版本编辑器](../app/src/main/java/com/yejing/artvault/VersionScreen.kt#L77) · [改名](../app/src/main/java/com/yejing/artvault/VersionScreen.kt#L838) |
| 03 | 分类 → 世界观、角色、标签及分组、文件夹 / 建档 → 新建文件夹 | 通用名称输入改为带拖动手柄、关闭键和底部确认按钮的面板。标签和分组撞名保留输入。统一精修从公共面板入手。 | [公共面板](../app/src/main/java/com/yejing/artvault/NamePrompt.kt#L16) · [标签](../app/src/main/java/com/yejing/artvault/TaxonomyScreen.kt#L925) · [世界观](../app/src/main/java/com/yejing/artvault/WorldScreen.kt#L240) · [角色](../app/src/main/java/com/yejing/artvault/RoleScreen.kt#L909) · [文件夹](../app/src/main/java/com/yejing/artvault/FolderScreen.kt#L453) · [建档](../app/src/main/java/com/yejing/artvault/ArtworkFields.kt#L292) |
| 05–06 | 我的 → 相册与导出 → 预览变更并同步到相册 | 不能核验时显示「同步已暂停」和原因。开关两种状态分别说明删除范围，含清理的同步按钮使用警示色。展开明细后，长清单可进入「查看全部」，路径可换行。看确认按钮在大字号和大数量下的宽度。 | [预览页](../app/src/main/java/com/yejing/artvault/MirrorScreens.kt#L399) · [路径清单](../app/src/main/java/com/yejing/artvault/MirrorScreens.kt#L790) · [导出设置](../app/src/main/java/com/yejing/artvault/AlbumExportPage.kt#L50) |
| 05 | 同页 → 导出范围与文件夹规则 / 校验相册 / 取消同步 | 针对归档和多余文件的清理确认可核对实际路径。取消后可选择保留或撤回本次新建的副本。已经覆盖的文件不随撤回还原。 | [归档规则](../app/src/main/java/com/yejing/artvault/MirrorScreens.kt#L81) · [确认明细](../app/src/main/java/com/yejing/artvault/MirrorScreens.kt#L780) · [校验清理](../app/src/main/java/com/yejing/artvault/AlbumExportPage.kt#L475) · [撤回卡片](../app/src/main/java/com/yejing/artvault/ui/component/ExportDialog.kt#L361) |
| 06–08 | 我的 → 维护与清理 → 一致性检查 | 增加「同步与文件完整性」。冲突详情显示相对路径及可判定的差异字段。异常时暂停相关修复。清理悬空引用前逐项列出受影响记录和类别。看长文件名、多行说明、滚动区与危险按钮。 | [检查项目](../app/src/main/java/com/yejing/artvault/Doctor.kt#L114) · [明细](../app/src/main/java/com/yejing/artvault/Doctor.kt#L440) · [清理确认](../app/src/main/java/com/yejing/artvault/Doctor.kt#L559) |
| 08 | 我的 → 回收站 → 恢复到稿库 | 原实体或关联目标缺失时，弹窗列出失效项。可取消等待同步，或确认移除失效引用并恢复。看「移除失效引用并恢复」长按钮。旧合并来源仍从操作历史进入。 | [回收站](../app/src/main/java/com/yejing/artvault/TrashScreen.kt#L162) · [旧版来源](../app/src/main/java/com/yejing/artvault/HistoryScreen.kt#L191) |
| 10 | 我的 → 向下滚到最后一项 | 调整可滚动区域与悬浮底栏的留白。「关于稿仓」能完整露出并点击。看手势导航、三键导航与不同字号。 | [底栏留白](../app/src/main/java/com/yejing/artvault/ProfileScreen.kt#L207) · [导航控件](../app/src/main/java/com/yejing/artvault/ui/component/BottomNav.kt) |

## Android · 保持视觉，重点回归操作

| 图组 | 路径和检查点 | 代码 |
| --- | --- | --- |
| 03–04 | 分类计数、文件夹封面与排序面板共用汇总。画师和标签选择器拆文件，保留已验证的全屏过渡、搜索、焦点和返回处理。 | [分类汇总](../app/src/main/java/com/yejing/artvault/TaxonomySummary.kt) · [卡片](../app/src/main/java/com/yejing/artvault/TaxonomyCards.kt) · [分组成员](../app/src/main/java/com/yejing/artvault/TagGroupMembersDialog.kt) · [画师](../app/src/main/java/com/yejing/artvault/ArtistPickers.kt) · [标签](../app/src/main/java/com/yejing/artvault/TagPickers.kt) · [公共外壳](../app/src/main/java/com/yejing/artvault/Suggestions.kt) |
| 09 | 回顾 → 角色 / 画师 → 详情与批量赋值。成功项退出选择，失败项留在原页面，回顾详情不继承展厅待整理条件。 | [回顾](../app/src/main/java/com/yejing/artvault/StatsScreen.kt#L78) · [结果归属](../app/src/main/java/com/yejing/artvault/GapQueue.kt#L40) |
| 10 | 回顾 → 海报 → 选图与排序。默认沿用收稿时间顺序和智能补空，手排后优先保持手动阅读顺序。还原默认顺序后恢复自动补空，仍按每批最多 4 页保存。 | [选图状态](../app/src/main/java/com/yejing/artvault/PosterScreen.kt#L67) · [分页与排布](../core/src/main/kotlin/com/yejing/artvault/PosterGeometry.kt) |
| 10 | 我的 → 主题配色、屏幕取字、标签分组与选标联动、相册与导出、维护与清理、关于稿仓。六个子页仍共用原页面外壳。 | [主题](../app/src/main/java/com/yejing/artvault/AppearancePage.kt) · [取字](../app/src/main/java/com/yejing/artvault/ScreenSensePage.kt) · [相册](../app/src/main/java/com/yejing/artvault/AlbumExportPage.kt) · [其余三页](../app/src/main/java/com/yejing/artvault/ProfileToolsPages.kt) |
| — | 我的 → 视觉识别与索引 / 相似、重复图检测。OCR 区分可重试失败与成功无文字，相似图分组转后台。角色头像、单件编辑、导入、双向关联和 CSV 导出的失败提示也有调整。 | [文字索引](../app/src/main/java/com/yejing/artvault/VisionIndexScreen.kt#L209) · [相似图](../app/src/main/java/com/yejing/artvault/SimilarDetector.kt#L222) · [头像](../app/src/main/java/com/yejing/artvault/ui/component/AvatarCrop.kt) · [编辑](../app/src/main/java/com/yejing/artvault/EditScreen.kt#L437) |
| — | 切换稿库、回到前台及恢复受阻。旧库的详情、多选和撤销条不跨库沿用。已选目录临时不可用时保留路径，提示进入演示库。 | [加载](../app/src/main/java/com/yejing/artvault/VaultStore.kt#L63) · [返回决策](../app/src/main/java/com/yejing/artvault/MainRouting.kt#L129) · [页面状态](../app/src/main/java/com/yejing/artvault/MainActivity.kt) |

## 桌面端

| 图组 | 路径与变化 | 代码 |
| --- | --- | --- |
| 11 | 图库多选 / 相似图 → 合并。新弹窗选择主稿、实付金额和冲突的关联称谓，未完成时底部提示待选项。重点看短窗口滚动条、长稿名、单选控件、隐藏金额后的选项。 | [合并弹窗](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopDialogs.kt#L983) · [执行与历史](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopVaultState.kt) |
| 12 | 侧栏 → 回顾统计。标题沿用「回顾」，柱图与主角色榜在隐藏金额时切换到件数。附属角色不分摊，未归入主角色的稿件单列。桌面件均含免费稿，手机付费均价保留原有口径。 | [回顾统计](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopToolsViews.kt#L87) · [侧栏](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopSidebar.kt) |
| 13 | 一致性体检 / 回收站。增加冲突与文件核验、清理确认、主动删除和旧合并来源切换。旧合并来源与普通清空分离。 | [体检](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopToolsViews.kt#L516) · [回收站](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopToolsViews.kt#L1191) · [确认框](../desktop/src/main/kotlin/com/yejing/artvault/desktop/Main.kt) |
| — | 表格、右侧检查器、角色头像、画师及标签编辑、多图对账。主要是失败文案、保存时机和金额显示修正，保留现有工作台。 | [检查器](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopInspectorPane.kt) · [表格](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopTableView.kt) · [实体编辑](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopTaxonomyViews.kt) · [网格](../desktop/src/main/kotlin/com/yejing/artvault/desktop/DesktopGridPane.kt) |

## 真机精修顺序

1. 先在自己的常用字体和字号下检查 01、02、03。确认下拉使用向下箭头，进入全屏页面使用向右箭头，键盘不会挡住输入和保存。
2. 用测试库重看 05–08 的警示色、路径换行、按钮宽度和取消后的返回位置。高风险确认保留明确的动作与数量。
3. 检查 09–10 在屏幕切换、批量部分失败、竖长图夹横图时的实际反馈。桌面端优先看 11 的短窗口和 12 的隐藏金额状态。
