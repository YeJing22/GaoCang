# 稿仓 GaoCang · v2 前后端架构盘点与优化建议（评审输入稿）

> 生成时间：2026-12-23 ｜ 基线分支：`feat/product-v2`（提交 `7aad89a`）
> 用途：在完成 v2 导航重构、回顾与海报精修后，按「前端 / 后端」分层梳理当前项目的结构性债务与演进方向，供协同评审与后续排期参考。

---

## 一、现状盘点：前后端边界与体量

稿仓是纯本地离线应用（Local-first + Syncthing 同步），没有远端服务器。按架构职责划分为三块：

| 模块 | 职责定位 | 代码规模（主代码 / 单测） | 代表性重型文件 |
| --- | --- | --- | --- |
| **`core/`（后端核心）** | 数据契约、原子写盘、操作流水账、回收站与引用核验、筛选/高级规则、回顾统计、体检与清理 | 29 文件 · **9,535 行** / 1,771 行单测 | `ArtworkCommands.kt` (1,384)、`OrderMatchCore.kt` (769)、`FilterRules.kt` (728)、`Entities.kt` (578)、`DoctorCore.kt` (562)、`Purge.kt` (536)、`Library.kt` (484)、`Filter.kt` (484) |
| **`app/`（移动端前端 + 端侧引擎）** | Compose UI、手势、动效、路由状态、以及若干尚未下沉的端侧引擎（相册镜像、相似图、海报、OCR/色卡、无障碍取字） | 98 文件 · **52,163 行** / 2,767 行单测 | `MainActivity.kt` (3,683)、`ProfileScreen.kt` (2,201)、`TaxonomyScreen.kt` (2,045)、`Suggestions.kt` (1,889)、`BrowseScreen.kt` (1,683)、`FilterSheet.kt` (1,544)、`LinksScreen.kt` (1,516)、`Motion.kt` (1,349)、`CaptureScreen.kt` (1,256)、`SimilarDetector.kt` (1,115)、`PosterGenerator.kt` (1,072)、`Mirror.kt` (1,021) |
| **`desktop/`（桌面端前端）** | Compose Desktop 独立界面 | 22 文件 · **21,088 行** | `DesktopGridPane.kt` (2,046)、`DesktopSidebar.kt` (1,778)、`DesktopVaultState.kt` (1,677) |

- **真实库参考规模**：约 1,295 件稿件、301 位画师、8 个稿库文件夹 + 9 个副库分类；长期目标应平稳支撑 3,000–10,000 件规模与跨设备 Syncthing 同步。
- **当前明显的不均衡**：业务逻辑与端侧服务在 `app/` 过度膨胀（5.2 万行），且多处纯算法/状态编排直接耦合在巨型 Composable 文件里。

---

## 二、前端建议（`app/` 与 `desktop/`）

### 1. 拆解 [MainActivity.kt](../app/src/main/java/com/yejing/artvault/MainActivity.kt)（3,683 行）：抽离 `VaultStore` 与 `AppRouter`
- **现状问题**：`Root()` 单个 Composable 里堆叠了 50+ 个 `remember` 导航/弹窗状态、33 处 `withContext(Dispatchers.IO)` 调度、以及跨 1,000+ 行的重复规则。最近暴露的几个真实 Bug（`folderLockedKind` 两处漂移、`StatsScreen` 与根部重复注册 `BackHandler`）本质都是「全局状态与路由散落在巨型 UI 文件里」。
- **建议做法**：
  - 抽出 **`VaultStore`**（非 Composable 状态容器或 ViewModel）：统一持有 `Screen`、`tick` 串行增量刷新、批量写入进度（`Busy`）、导出/合并/删除/标星命令分发、4 秒撤销条状态。
  - 抽出 **`AppRouter`**：集中声明 Tab、覆盖层栈、详情上下文与唯一返回键仲裁函数，让「哪个页面在栈顶、按返回退哪一层」变成可写纯 JVM 单测的状态机，而不是靠多处 `BackHandler` 顺序碰运气。
  - *注意*：遵守 `AGENTS.md`，跨编辑/版本管理的状态仍按 `art.id` 持有，不引入破坏性的导航框架重造。

### 2. 清理已退役双轨代码，拆分超 1,500 行的重型页面
- **清理旧链路**：详情页已长期稳定使用「页内版本模式」，但旧版 [VersionScreen.kt](../app/src/main/java/com/yejing/artvault/VersionScreen.kt)（1,039 行）及 `MainActivity` 中的 `versionOf` 回退分支仍在维护；建议确认彻底不再使用后整条下线，减少回归面。
- **按二级页拆分巨型文件**：
  - [ProfileScreen.kt](../app/src/main/java/com/yejing/artvault/ProfileScreen.kt)（2,201 行）内嵌 6 个二级设置页（主题、屏幕取字、标签联动、相册同步、维护清理、关于），适合按二级页拆出独立文件；
  - [TaxonomyScreen.kt](../app/src/main/java/com/yejing/artvault/TaxonomyScreen.kt)（2,045 行）与 [Suggestions.kt](../app/src/main/java/com/yejing/artvault/Suggestions.kt)（1,889 行）可将各 Tab 内容与弹窗拆开，降低单次重组与阅读心智负担。

### 3. 沉淀前端公共规范组件与关键状态机测试
- `AGENTS.md` 记录的踩坑大多集中在前端交互（返回键先后注册、覆盖层点击穿透、卡片行贴边波纹、切页状态丢失）。
- 建议将已验证的控件模式收口到 `ui/component/`（如全屏滑入页、带安全返回守卫的二级页壳、贴边可点设置卡），并为 `AppRouter` / `GalleryScope` + `Filter` 交互补齐核心单测（如已建的 [MainRoutingTest.kt](../app/src/test/java/com/yejing/artvault/MainRoutingTest.kt) 模式）。

### 4. 明确 [desktop/](../desktop/src/main/kotlin/com/yejing/artvault/desktop) 桌面端的长期定位
- 手机端 v2 已演进到「4 视角展厅 / 副库融入文件夹 / 新版回顾与海报 / 关系网 v2 / 新合并流水账」，桌面端仍停留在旧一代心智与旧合并逻辑（[AGENTS.md](../AGENTS.md) 明确标明旧 `ArtworkCommands.merge()` 仅留作桌面端兼容）。
- 建议尽早决策方向：
  - **路径 A（对齐同步）**：待手机端 v2 发版后，将 `Review` / `PosterLayout` / `RoleConnections` / 新合并接入桌面端；
  - **路径 B（角色收窄）**：明确桌面端只做「大屏批量建库 + 米画师账单匹配 + 表格批量整理 + 维护导出」，不强求与手机端浏览体验 1:1 同步，防止两套大 UI 长期互相拖累。

---

## 三、后端建议（`core/` 与本地存储 / 引擎层）

### 1. 增加 Syncthing 同步冲突文件检测（投入小、收益高）
- **现状盲区**：一稿一 JSON + 内容寻址 `blobs/` 对 Syncthing 极友好，但**单文件实体表**（`meta/taxonomy.json`、`meta/tags.json`、`meta/folders.json`）在双端并发编辑时，Syncthing 会静默生成 `*.sync-conflict-*` 文件；当前应用完全不感知，用户可能在不知情下丢掉一端修改。
- **建议做法**：
  - 在 [DoctorCore.kt](../core/src/main/kotlin/com/yejing/artvault/DoctorCore.kt) 增加 `meta/` 目录的 `.sync-conflict-*` 扫描项，并在启动或「维护与清理」中显式提示冲突文件清单；
  - 后续可评估是否为实体表增加轻量「保留较新 / 查看差异 / 清理冲突副本」引导（注意不违背原子写与不删原文件原则）。

### 2. 把「写在 `app/` 里的纯引擎逻辑」下沉到 `core/`
- 当前多个核心后端模块直接留在 `app/` 中：
  - [Mirror.kt](../app/src/main/java/com/yejing/artvault/Mirror.kt)（1,021 行，相册镜像计划、文件名模板与校验）
  - [SimilarDetector.kt](../app/src/main/java/com/yejing/artvault/SimilarDetector.kt)（1,115 行，感知哈希聚簇与相似图编排）
  - [PosterLayout.kt](../app/src/main/java/com/yejing/artvault/PosterLayout.kt)（纯 1080 设计坐标瀑布流分页与前瞻补空算法）
- **建议做法**：将不依赖 `android.*` / `Compose` 的纯计划与算法层下沉到 `core/`，保留极薄的 Android 图像解码 / MediaStore 适配层在 `app/`。好处：可直接跑毫秒级纯 JVM 单测，且桌面端与手机端天然共享同一套算法与规则。

### 3. 引入内存倒排索引 `VaultIndex`（不改写盘格式，为 3,000–10,000 件铺路）
- **现状瓶颈**：当前 `LibraryCache` 仅做整库单文件 JSON 快照，加载后大量高频查询（详情页反链扫描 `allArts.mapNotNull`、`referenceLinkStats`、角色/画师/标签计数、筛选实时计数）都在内存里线性遍历 `List<Art>`。1,295 件尚流畅，增至 5,000+ 件时在中低端机上会明显卡顿。
- **两阶段演进（严守 `meta/` 纯 JSON 为唯一真相来源）**：
  - **阶段 1（轻量内存索引 `VaultIndex`）**：随 `load` / `loadPatched` 同步构建 `byId`、`backlinksByTarget`、`artsByRole`、`artsByArtist`、`artsByTag`、`artsByFolder`、`referenceLinkedIds`，把全库遍历从 $O(N)$ 降到 $O(1)$，零落盘风险。
  - **阶段 2（远期 · 破 3,000–5,000 件时）**：在设备本地缓存目录引入可随时删掉重建的只读 **SQLite / FTS5 衍生索引**（类似当前 `vault_art_cache_v5.json` 的升级版），同时加速冷启动、多条件筛选与关键词/OCR 全文检索，彻底不碰 `meta/`。

### 4. 通过「体检可选规整」逐步清理历史 Schema 兼容包袱
- **现状债**：读写层长期承载多代兼容分支——`received_inferred` vs `received_at_guessed`、`artist_id` vs `artist_ids`、旧版 `kind=derived/fill` vs `non_art`、旧版单向反链反推、以及旧版 `.trash/` 合并来源。
- **建议做法**：在 `DoctorCore` 中提供一项**显式、可选、原子可核验**的「规范化历史元数据」维护动作（全部经由 `ArtworkCommands.commit()` 原子写盘），把老数据一次性洗净到干净的 v2 契约；待确认存量库规整完毕后再评估收紧读取兼容分支。

### 5. 收口实体写并发与「按需原图」抽象（为 `cloud` 分支铺路）
- **写序列化**：目前 `ArtworkCommands` 有 `mutationLock`，但 `ArtistBook` / `TagBook` / `Taxonomy` / `FolderBook` 仍以内存快照整文件覆写为主。建议统一收口到单通道串行写协调器，避免批量内联建实体与独立实体编辑并发交错。
- **原图/缩略图访问解耦**：[v2-next-todo.md](v2-next-todo.md) 规划了独立的 `cloud` 轻量库分支（手机端仅常驻 `thumbs/`，看原图或导出 2160px 海报时按需拉取 `blobs/`）。目前 `Library.blob(ver)` 假定原图永远本地立即可用；提前将原图读取抽象成显式状态（本地就绪 / 仅云端待拉取 / 缺失），能大幅降低未来接 `cloud` 分支时的界面改造成本。

---

## 四、不可破坏的工程底线（评审时必须前置约束）

所有优化方案均须严格遵守 [AGENTS.md](../AGENTS.md)：
1. **数据契约不动摇**：`meta/artworks/<ULID>.json` 一槽一文件、`blobs/<sha前2位>/<sha>.<ext>` 内容寻址、所有写盘 `.tmp` + rename 且失败绝不先删原文件、稿件 JSON 写入统一过 `ArtworkCommands.commit()`。
2. **口径与防护不退化**：`0` 元免费稿用 `!= null`、可空字段必走 `strOrNull()`、删实体必清稿件引用、删除类动作不进操作历史、删/合并永不动 blob。
3. **包体与交付**：仅 `arm64-v8a`，每次出包同步到 `D:\ArtVault\`。

---

## 五、建议分期与待 Codex 重点评估的问题

### 建议分期
- **P0（v2 发版前后，低风险高收益）**：
  1. `DoctorCore` 接入 Syncthing `.sync-conflict-*` 冲突检测；
  2. 下线已退役的旧 `VersionScreen` / `versionOf` 回退链路。
- **P1（v2.1 工程化收口）**：
  1. 拆薄 `MainActivity.kt`（抽 `VaultStore` + `AppRouter` 并补路由/返回键状态机单测）；
  2. 新增内存倒排索引 `VaultIndex`，消除多处全表扫描；
  3. 拆解 `ProfileScreen.kt` / `TaxonomyScreen.kt` 巨型文件。
- **P2（中远期演进）**：
  1. `Mirror` / `PosterLayout` / `SimilarCore` 引擎下沉 `core/`；
  2. 决定 `desktop/` 定位；
  3. 面向 `cloud` 分支与 5,000+ 件规模落地按需原图抽象与本地只读 SQLite/FTS5 衍生缓存。

### 希望 Codex 重点挑刺与把关的问题
1. **投入产出比取舍**：上述 P0/P1/P2 中，哪些改造在当前 1,300 件规模下属于「过度设计 / 过早抽象」，应该延后甚至不做？
2. **拆分粒度**：`MainActivity.kt` 拆出 `VaultStore` + `AppRouter` 时，如何划清 Compose 状态与纯 Kotlin 状态机的边界，避免拆完反而多出一层样板胶水或引发 Compose 额外重组？
3. **单文件实体表与 Syncthing**：除了检测 `.sync-conflict-*` 提示用户，是否有必要把 `tags.json` / `taxonomy.json` 做更细粒度的拆分，还是保持单文件 + 冲突检测 + 辅助合并工具更稳妥？
4. **本地索引方案**：在 3,000–10,000 件区间，纯内存 `VaultIndex` + 现有 `LibraryCache` 升级（如增量更新而非整库序列化）是否已经足够，还是有必要引入 SQLite/FTS5？
5. **桌面端策略**：结合现有 `core/` 复用度，桌面端更推荐走「同步 v2 核心功能」还是「收窄为重型管理辅助工具」？
