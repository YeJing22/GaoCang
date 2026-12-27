# 体检与救援界面回归

在仓库根目录运行。脚本通过 Gradle 初始化脚本单独引入 Robolectric 和 Compose 测试依赖，使用模拟 Android 15、JUnit 临时稿库和合成图片。不会生成安装包、连接真机、访问用户稿库或打开通讯应用。

```powershell
.\tools\doctor-qa\run.ps1
.\tools\doctor-qa\run.ps1 -Offline -Tests '*DoctorRescueUi*'
```

常规 JVM 测试仍走 `gradlew.bat :core:test :app:testDebugUnitTest`。这些额外的界面测试只在显式传入此初始化脚本时加入，产物位于 `.tmp/doctor-qa/`。首次运行需要可用的 Gradle 依赖源、Java 21 和 Android SDK。离线模式需提前缓存测试依赖与 Robolectric Android API 35 镜像。在 Windows 安装了 Android Studio 时会为截图加载布局工具的本机字体。

- `src/DoctorRootUi.kt` 测试合并失败、定位、重新预览、退出、多选和删项保护。
- `src/DoctorRescueUi.kt` 用有两个版本的免费稿与共享原图验证备份、恢复、二次确认、外部变化和撤回。覆盖 320、360、362 dp 宽度和 1.45 倍字体。
- `src/DoctorEmergencyUi.kt` 测试坏日志导致的启动拦截和应急备份。
- `src/DoctorReportUi.kt` 和 `src/DoctorSmokeUi.kt` 测试体检聚焦、返回和分享 Intent。Windows 的测试输入适配 Android 的路径分隔符，只检查只读 URI 与授权，无法验证各厂商的文件管理器或通讯软件。

HTML 报告在 `.tmp/doctor-qa/out/app/reports/tests/testDebugUnitTest/index.html`，截图在 `.tmp/doctor-qa/screens/`。截图可能含本机临时目录，外发前请检查。
