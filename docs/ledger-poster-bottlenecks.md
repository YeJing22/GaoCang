# 稿仓 GaoCang · 账本与海报现状瓶颈分析（重构输入稿）

> 生成时间：2026-12-23 ｜ 基线分支：`feat/product-v2`
> 本文保留重构前的分析，行号对应提交 `6e0fcce`。新版手机端入口为「我的 → 回顾」，已实现的功能与待验收场景见 [v2 后续清单](v2-next-todo.md)。
> 代码依据：[StatsScreen.kt](../app/src/main/java/com/yejing/artvault/StatsScreen.kt)、[DoctorCore.kt](../core/src/main/kotlin/com/yejing/artvault/DoctorCore.kt)、[PosterScreen.kt](../app/src/main/java/com/yejing/artvault/PosterScreen.kt)、[PosterGenerator.kt](../app/src/main/java/com/yejing/artvault/PosterGenerator.kt)。

---

## 一、产品定位与核心使用场景

- **账本**：用户日常最真实的需求非常聚焦——**看「各角色总计花费/件数」与「按时间（年/月）总计花费/件数」**，偶尔反查画师消费；不是通用的复杂 BI 报表看板。
- **海报**：高频核心功能，用于在月末/年末或某位 OC 阶段性收稿后，生成可收藏、可发动态的质感画册长图。
- **天然联动**：账本的「某个年份 / 某个月份 / 某位角色」与海报的「年度 / 月度 / 角色合集」本质上是同一批作品的两种出口，目前却完全割裂。

### 必须严守的数据口径（不可破坏）
- **仅统计普通稿件**（`art.counted`，即 `ArtKind.Artwork`）；副库/非稿件永不计入账本支出与件数。
- **`0` 元是有效免费稿，`null` 才是未记价**；判断必须用 `!= null`，绝不能用 `> 0`。
- **附属角色永不参与人数统计与角色分摊**（沿用 `Art.shareFor(roleId, petIds)`）；无主角色或仅附属角色的稿件保留在总支出中，角色分摊为 `0`。
- **合作画师按各自份额统计**（`Art.artistShareFor(artistId)`）；「自制」不算「待填画师」。
- **隐私隐藏金额**（`LocalHidePrices`）在账本所有金额数字与图表高度/标签上都必须生效。

---

## 二、账本（`StatsScreen.kt` + `DoctorCore.kt`）的 4 大瓶颈

### 1. 核心信息架构错位：最常看的「角色合计」与「时间合计」缺失
- **无时间维度切换与汇总**：[StatsScreen.kt#L152-L246](../app/src/main/java/com/yejing/artvault/StatsScreen.kt#L152-L246) 的概览页只有全库累计总支出 + 6 根既无月份标注也无金额数值的迷你柱（`SixMonthBars`，仅装饰作用）；无法选择「按年（2026 / 2025 / 全部）」或查看各月明细支出。页面底部甚至还留着旧占位文案：「月份支出曲线、单价 Top 这些图，等库整理完再补」（`L240`）。
- **无角色消费汇总榜**：角色人均分摊口径 `Art.shareFor(roleId, petIds)` 已在 [RoleScreen.kt#L193](../app/src/main/java/com/yejing/artvault/RoleScreen.kt#L193) 运行稳定，但账本里完全没有角色维度的横向对比，想看各角色花了多少只能逐个点进角色页。
- **低价值板块占主位**：「世界观分布」占据了概览页下半壁江山，但用户已明确世界观权重极低。

### 2. 「画师」Tab 与「分类 → 画师」定位重叠，且缺乏账本视角
- [StatsScreen.kt#L397](../app/src/main/java/com/yejing/artvault/StatsScreen.kt#L397) 的画师页只按件数降序平铺（[DoctorCore.kt#L510](../core/src/main/kotlin/com/yejing/artvault/DoctorCore.kt#L510)），没有「按总支出 / 按件数 / 按均价」排序切换，也无搜索（301 位画师纯滑难以定位）。
- 作为「画师反查」，它与「分类 → 画师」完全重复；作为「消费排行」，它又不能按金额排。

### 3. 金额口径拆解不够清晰，且所有数字都是「死数据」无法下钻
- **免费稿与付费稿混算均价**：`StatsScreen.kt#L155` 的 `avg = total / priced.size` 把 `0` 元免费稿计入分母，拉低付费约稿均价；未拆分「付费件数 / 0 元无偿件数 / 未记价件数 / 自制件数」。
- **角色分摊总和 ≠ 总支出**：若新增角色花费榜，需要明确说明或单独呈现「未归入主角色（无角色 / 仅附属）」的那部分支出，避免用户心算加总发现对不上。
- **缺少下钻与联动**：点某个月份、某位角色或「单件最高」无法查看对应作品，也无法直接一键生成该周期/角色的海报。

### 4. 窄屏排版与控件语言滞后于 v2
- 362 dp 宽下 `ArtistRow`（[StatsScreen.kt#L454](../app/src/main/java/com/yejing/artvault/StatsScreen.kt#L454)）左侧占去 `24dp 排名 + 3×36dp 缩略图 ≈ 148dp`，留给画师名和「件数 · 金额 · 最近日期」的宽度不足 130 dp，副标题极易被省略号截断。
- 顶部仍使用旧版 `ChipPill`（「隐藏金额」`L102`）与静态说明小字（`L114`、`L240`、`L434`），与 v2 极简规范脱节。

---

## 三、海报（`PosterScreen.kt` + `PosterGenerator.kt`）的 5 大瓶颈

### 1. 画质与裁切硬伤（最影响出图观感）
- **① 强制裁剪伤及长图与宽图**：[PosterGenerator.kt#L276](../app/src/main/java/com/yejing/artvault/PosterGenerator.kt#L276) 将单格高宽比硬夹在 `[0.55f, 2.0f]`，且绘制时用 `drawCenterCrop`（`L461`）。真实稿库含 **91 张长短边超过 2 倍的竖长立绘或宽幅横图**，很容易切掉人物头顶、鞋底或左右角色。
- **② 导出优先读 640px 缩略图导致发糊**：[PosterGenerator.kt#L271](../app/src/main/java/com/yejing/artvault/PosterGenerator.kt#L271) 的 `lib.thumb(v) ?: lib.blob(v)` 在高清导出时仍优先读 640px 缩略图，2 列大格导出明显二次模糊；且 3–4 列在 1080px 总宽下每格仅 ~230px，经社交平台压缩后细节损失严重。
- **③ 透明底 PNG 与暗色底板融合粗糙**：原图透明通道直接绘制在 `th.card` 上，若导出选了暗色主题或缩略图边缘带半透明，容易显灰/生硬，缺少透明底底衬策略选择。

### 2. 入选图与版本缺乏局部微调能力
- 海报强制取每槽 `art.primary` 主图，进入海报页后无法：
  - 临时剔除 1–2 张不想入画的稿（如草稿、梗图）；
  - 临时调序（把最惊艳的一张置顶当视觉焦点）；
  - 为多版本槽位切换非主图版本（如主图是透明底，但海报想用带背景版）。

### 3. 分页策略与预览体验割裂
- **均分切页会腰斩月份**：[PosterGenerator.kt#L37](../app/src/main/java/com/yejing/artvault/PosterGenerator.kt#L37) 按最多 `4 页 × 60 件 = 240 件` 机械均分，开启「按月分隔」时会把同一个月硬劈到两张海报的尾和头。
- **无页级预览缓存 + 无法缩放细看**：切换分页每次都重绘整张 Bitmap；预览区仅支持竖滚、不能双指放大检查裁切与刊头文字；多页切换条仍在使用 `horizontalScroll` + `ChipPill`（[PosterScreen.kt#L273](../app/src/main/java/com/yejing/artvault/PosterScreen.kt#L273)）。

### 4. 模板适配与实用展示项不足
- **硬编码刊头高度在边界态易拥挤/截断**：`Editorial / Polaroid / Museum` 三个模板的 `headerH` 与字号手工写死，长标题或 3–5 位角色名时只能 `ellipsize` 截断。
- **暗色主题违和**：拍立得模板的卡框在暗夜黑金主题下仍硬编码 `0xFFFFFDFA` 刺眼亮白（`L424`、`L957`）。
- **缺少发动态常用信息项**：目前只有纯装饰性英文落款（`GAOCANG ARCHIVE`）与标题/角色名，不能按需展示「共 N 件」「时间跨度」或「画师鸣谢名单」（约稿合集分享的高频刚需）。
- **旧版弹窗壳**：[PosterSettingsDialog](../app/src/main/java/com/yejing/artvault/PosterScreen.kt#L540) 仍是手写居中遮罩 `Box` + 偏挤的 `38dp` 输入框，未对齐 v2 的 `AppModalSheetHost` / `RuleSheet` 体系。

### 5. 入口偏藏，且与账本断联
- 目前海报没有从账本直达的入口（如在账本选「2026 年」或「某月」或「某角色」后直接生成对应回顾海报），只能去图库手动配筛选再找入口触发。

---

## 四、给下一步重构的建议切入点

1. **账本先做减法再补刚需**：砍掉低频的「世界观分布」和重复的纯反查式「画师列表」，聚焦成 **时间总览（全部 / 按年 / 各月明细）+ 角色花费榜（主角色分摊 + 未归属项透明说明）+ 画师消费榜（支持按金额/件数切换与搜索）**；任意时间段、角色、画师都支持 **点击看稿** 与 **一键生成海报**。
2. **海报优先修画质、取景与排版**：高清导出直接读原图（`lib.blob(v)` 降采样，缩略图仅做兜底与快速预览）；提供合理的高清宽幅档位与「完整留白 / 居中裁切」或更宽容的高宽比上限；按月分隔时尽量按月边界分页；支持预览缩放、页级缓存、临时剔除/换版/调序与可选「画师鸣谢 / 件数」落款，并将内容设置升级为统一的底部抽屉。
