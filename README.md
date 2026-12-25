# 稿仓 GaoCang

面向约稿收藏与整理场景的**跨端离线稿件管理工具**（Android 原生 Kotlin + Jetpack Compose & Windows Compose Desktop）。  
所有元数据与原图均以开放的本地文件格式保存在用户自选目录，**零联网、无账号、无云端绑定**，天然适配 Syncthing 等跨设备同步方案。

👉 **安装包下载页（支持国内免翻墙加速直连）**：<https://yejing22.github.io/GaoCang/>（打开即可一键下载最新版 Android `.apk` 与 Windows 绿色便携版 `.zip`）

## 仓库结构（Monorepo）

```text
GaoCang/
├── core/                    # Android 与 Windows 桌面端共享的数据模型、写入命令与体检核心
├── app/                     # Android 原生应用（Kotlin + Jetpack Compose）
├── desktop/                 # Windows 桌面端（Compose Multiplatform / Desktop）
├── tools/mihuashi-bridge/   # 配套本地浏览器扩展（米画师约稿记录提取助手，Manifest V3）
├── docs/                    # 官方一键下载落地页（GitHub Pages 自动同步最新 Release）
└── scripts/                 # Windows 绿色便携版打包脚本（package-desktop.ps1）
```

## 核心功能

- **多版本稿件槽位与胶片条**：同一约稿的带背景 / 透明底 / 线稿 / 拆分图归入同一槽位，支持主图置顶、版本排序、无损回收站恢复、底部多版本胶片条、全屏原地展开浮层与「摊开多版本」浏览模式。
- **四个图库视角**　手机和桌面默认打开「展厅」，展示普通稿件和星标副库。切到「参考」看常用参考及关联设定，「副库」查看制品、制图和捏人等作品，「全部」显示整个稿库。
- **回顾**　两端都能按年、月、全部年份或日期未记查看收稿与支出，按角色分摊、按画师份额反查作品。隐藏金额后显示件数。
- **晒稿海报与角色关系网（手机端）**　手机端可从回顾或临时选图制作海报，换版、调序、按月分隔并添加画师鸣谢，每批最多 4 页，每页最多 60 件。
- **实体化分类体系**：世界观、角色（含自定义头像、跨世界观选人与附属/宠物分摊排除）、画师（主名与别名可视化管理、主页外链）、标签（分组与角色联动折叠）、归档文件夹均按 ID 关联，重命名与合并自动同步。
- **分组入库与待整理**　同一批图片可以拆成多件，每件单独填写资料、价格和版本。副库支持筛选待填画师等八类缺口，普通稿件还可筛选待记价格。支持原稿和衍生作品双向关联。
- **Windows 工作台**　支持多标签、表格录入、多选保护、拉框、双图对照、置顶参考和订单配对。详见[桌面端改动清单与界面索引](docs/desktop-v2-changes.md)。
- **相册镜像导出（手机端）**：
  - 按文件夹独立设置 **「全部版本 / 仅主图 / 不导出」** 三态策略，自定义文件名模板（日期 / 角色 / 标题 / 版本）；
  - 同步前全屏 **变更预览（Dry-Run）** 与按需 **深度 SHA-256 哈希复核**、手动删图磁盘对账自愈、可选自动清理多余文件（直接释放空间，不进系统「最近删除」）。
- **操作历史与一致性体检**　编辑、合并可在本机最近 5 步内撤销和重做。主动删除的稿件和版本进入回收站，旧版合并来源独立保留。彻底删除前核验共享原图和受影响的历史。

## 配套浏览器扩展：米画师约稿提取助手（`tools/mihuashi-bridge`）

桌面端「约稿对账配对」支持搭配本仓库内置的纯离线 Chrome / Edge 扩展 [tools/mihuashi-bridge](tools/mihuashi-bridge/README.md) 使用：

- **下载桌面便携版已自带**：解压 `GaoCang-*-windows-portable.zip` 后，扩展位于 `GaoCang\tools\mihuashi-bridge\`，在桌面端「约稿对账配对」页点击 **「获取米画师提取插件 / 脚本」→「打开扩展目录」** 即可一键定位。
- **1 分钟安装步骤**：
  1. 浏览器地址栏打开 `edge://extensions`（或 `chrome://extensions`），开启右上角 **「开发者模式」**；
  2. 点击 **「加载解压缩的扩展」**，选择 `tools/mihuashi-bridge` 目录；
  3. 正常浏览米画师订单/企划页面，点击右下角悬浮条 **「复制 JSON」**；
  4. 切回桌面端稿仓 → **「约稿对账配对」→「从剪贴板粘贴订单」** 即可看图核对一键入账。
- 详细说明与隐私承诺见 [tools/mihuashi-bridge/README.md](tools/mihuashi-bridge/README.md)。

## 数据目录结构

在手机端「我的 → 更换库目录」或桌面端启动向导中可选择已有目录，或在任意可写目录下初始化新库：

```text
<VaultRoot>/
├── meta/
│   ├── artworks/<ULID>.json    # 一槽一文件，内嵌 versions[]
│   ├── taxonomy.json           # 世界观与角色定义
│   ├── artists/<id>.json       # 画师实体（name / aliases / homepage）
│   ├── tags.json               # 标签实体与分组
│   ├── folders.json            # 归档文件夹实体
│   ├── avatars/<roleId>.webp   # 角色头像
│   ├── mirror.json             # 相册镜像 manifest
│   └── artworks/.trash/        # 回收站（整槽与单版本快照）
├── blobs/<sha前2位>/<sha>.<ext> # 内容寻址原图（含 .nomedia）
└── thumbs/<sha>.w640.webp      # 缩略图缓存（含 .nomedia）
```

## 隐私与权限说明

- **无联网权限**：Android 端显式移除 `INTERNET` / `ACCESS_NETWORK_STATE` 权限，所有读写与视觉索引均在本地完成。
- **所有文件访问权限（`MANAGE_EXTERNAL_STORAGE`）**：仅用于读写用户自选的本地稿仓目录及导出相册镜像，方便跨设备同步与备份。
- **无障碍服务（可选，`ScreenSenseService`）**：用于辅助提取米画师约稿文字信息，仅在用户手动点击悬浮球时读取一次当前屏幕文本，不监听键盘输入、不后台采集；可选配合 **Shizuku** 在启动稿仓时自动恢复被系统关闭的无障碍服务。

## 构建指南

环境要求：JDK 17 + Android SDK Platform 37（`sdkmanager "platforms;android-37.2"`，依赖最低要求 `compileSdk` 37）。

```bash
# 运行全部单元测试（core + desktop + app）
./gradlew :core:test :desktop:test :app:testDebugUnitTest

# 构建 Android Debug / Release 包
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

```powershell
# 打包 Windows 绿色便携版（含内置精简 JRE、原生启动器与 tools/mihuashi-bridge）
powershell -NoProfile -ExecutionPolicy Bypass -File "scripts\package-desktop.ps1"
```

Release 签名支持在 `local.properties` 或环境变量中配置：`RELEASE_STORE_FILE`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`。未配置时默认回退 debug 签名以便本地验证。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
