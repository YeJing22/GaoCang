param(
    [switch]$SkipZip
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$javaHome = "C:\Program Files\Android\Android Studio\jbr"
if (-not (Test-Path "$javaHome\bin\java.exe")) {
    throw "未找到 Android Studio 内置 JBR：$javaHome"
}
$env:JAVA_HOME = $javaHome

$csc = "C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
$dialogSrc = Join-Path $root "desktop\src\main\win32\GaoCangDialog.cs"
if (Test-Path $dialogSrc) {
    $dialogResDir = Join-Path $root "desktop\src\main\resources\win32"
    New-Item -ItemType Directory -Force -Path $dialogResDir | Out-Null
    $dialogExe = Join-Path $dialogResDir "GaoCangDialog.exe"
    & $csc /nologo /target:winexe /optimize+ /reference:System.Windows.Forms.dll "/out:$dialogExe" $dialogSrc
    if ($LASTEXITCODE -ne 0) { throw "编译原生文件选择器辅助程序 GaoCangDialog.exe 失败" }
}

Write-Host "[1/5] 同步桌面端运行库 JAR..."
& .\gradlew.bat --offline :desktop:syncPortableJars
if ($LASTEXITCODE -ne 0) {
    & .\gradlew.bat :desktop:syncPortableJars
    if ($LASTEXITCODE -ne 0) { throw "Gradle 构建失败" }
}

$outDir = Join-Path $root "dist\GaoCang"

# 检测 dist\GaoCang 下的稿仓桌面版是否仍在运行：若占用文件则弹原生置顶提示框，等用户关闭后再继续
$runtimePrefix = (Join-Path $outDir "runtime\").ToLowerInvariant()
function Get-RunningGaoCangDesktop {
    Get-CimInstance Win32_Process -Filter "Name = 'javaw.exe' OR Name = 'GaoCang.exe'" -ErrorAction SilentlyContinue |
        Where-Object { $_.ExecutablePath -and $_.ExecutablePath.ToLowerInvariant().StartsWith($outDir.ToLowerInvariant()) }
}
$running = @(Get-RunningGaoCangDesktop)
if ($running.Count -gt 0) {
    Add-Type -AssemblyName System.Windows.Forms
    while ($running.Count -gt 0) {
        $res = [System.Windows.Forms.MessageBox]::Show(
            "检测到稿仓桌面版（GaoCang）正在运行，文件被占用无法覆盖。`r`n`r`n请先关闭稿仓窗口，再点击「重试」继续打包。",
            "稿仓桌面端打包提示",
            [System.Windows.Forms.MessageBoxButtons]::RetryCancel,
            [System.Windows.Forms.MessageBoxIcon]::Information,
            [System.Windows.Forms.MessageBoxDefaultButton]::Button1,
            [System.Windows.Forms.MessageBoxOptions]::DefaultDesktopOnly
        )
        if ($res -ne [System.Windows.Forms.DialogResult]::Retry) {
            throw "用户取消打包（稿仓桌面版仍在运行）"
        }
        Start-Sleep -Seconds 2
        $running = @(Get-RunningGaoCangDesktop)
    }
}

# 保留用户本机数据目录 dist\GaoCang\data\（库路径、偏好、orders_cache.json、延后/跳过记录与操作历史绝不清空）
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
foreach ($sub in @("app", "runtime", "tools")) {
    $subPath = Join-Path $outDir $sub
    if (Test-Path $subPath) { Remove-Item $subPath -Recurse -Force }
}
$oldExe = Join-Path $outDir "GaoCang.exe"
if (Test-Path $oldExe) { Remove-Item $oldExe -Force }
New-Item -ItemType Directory -Force -Path (Join-Path $outDir "app") | Out-Null

Write-Host "[2/5] 复制运行 JAR..."
Copy-Item (Join-Path $root "desktop\build\portable\app\*") (Join-Path $outDir "app") -Recurse -Force

Write-Host "[3/5] 嵌入精简内置 JRE 运行时..."
$runtimeDir = Join-Path $outDir "runtime"
New-Item -ItemType Directory -Force -Path $runtimeDir | Out-Null
foreach ($sub in @("bin", "conf", "lib", "release")) {
    $srcSub = Join-Path $javaHome $sub
    if (Test-Path $srcSub) {
        Copy-Item $srcSub (Join-Path $runtimeDir $sub) -Recurse -Force
    }
}

Write-Host "[4/5] 编译原生 Windows 无黑框启动器 GaoCang.exe..."
$csc = "C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
$csFile = Join-Path $env:TEMP "gaocang_launcher.cs"
@'
using System;
using System.Diagnostics;
using System.IO;

class Program {
    [STAThread]
    static void Main() {
        string dir = AppDomain.CurrentDomain.BaseDirectory;
        string javaw = Path.Combine(dir, "runtime", "bin", "javaw.exe");
        var psi = new ProcessStartInfo(
            javaw,
            "--enable-native-access=ALL-UNNAMED -Dfile.encoding=UTF-8 -cp \"app\\*\" com.yejing.artvault.desktop.MainKt"
        );
        psi.WorkingDirectory = dir;
        psi.UseShellExecute = false;
        Process.Start(psi);
    }
}
'@ | Set-Content -Path $csFile -Encoding UTF8

$ico = Join-Path $root "desktop\src\main\resources\gaocang.ico"
$exe = Join-Path $outDir "GaoCang.exe"
& $csc /nologo /target:winexe /optimize+ "/win32icon:$ico" "/out:$exe" $csFile
if ($LASTEXITCODE -ne 0) { throw "编译 GaoCang.exe 启动器失败" }
Remove-Item $csFile -Force -ErrorAction SilentlyContinue
New-Item -ItemType File -Force -Path (Join-Path $outDir ".portable") | Out-Null

# 通知 Windows Shell 刷新资源管理器与快捷方式图标缓存，避免旧图标残留
try {
    Add-Type -Namespace Win32 -Name ShellIconRefresh -MemberDefinition '[System.Runtime.InteropServices.DllImport("shell32.dll")] public static extern void SHChangeNotify(int wEventId, int uFlags, System.IntPtr dwItem1, System.IntPtr dwItem2);' -ErrorAction SilentlyContinue
    [Win32.ShellIconRefresh]::SHChangeNotify(0x08000000, 0x0000, [IntPtr]::Zero, [IntPtr]::Zero)
} catch {}

$bridgeSrc = Join-Path $root "tools\mihuashi-bridge"
if (Test-Path $bridgeSrc) {
    $bridgeDst = Join-Path $outDir "tools\mihuashi-bridge"
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $bridgeDst) | Out-Null
    Copy-Item $bridgeSrc $bridgeDst -Recurse -Force
}

$zipPath = Join-Path $root "dist\GaoCang-0.4.0-windows-portable.zip"
if ($SkipZip) {
    Write-Host "[5/5] 已跳过便携 ZIP 打包（-SkipZip）"
    Write-Host ""
    Write-Host "打包完成！"
    Get-Item $exe | Select-Object FullName, @{N="SizeMB";E={[math]::Round($_.Length / 1MB, 2)}}, LastWriteTime | Format-Table -AutoSize
} else {
    Write-Host "[5/5] 生成绿色便携 ZIP 压缩包（自动排除本机 data 目录）..."
    if (Test-Path $zipPath) { Remove-Item $zipPath -Force }
    $stageDir = Join-Path $env:TEMP ("gaocang_zip_stage_" + [guid]::NewGuid().ToString("N").Substring(0, 8))
    $stageApp = Join-Path $stageDir "GaoCang"
    New-Item -ItemType Directory -Force -Path $stageApp | Out-Null
    try {
        foreach ($item in @("app", "runtime", "tools", "GaoCang.exe", ".portable")) {
            $srcItem = Join-Path $outDir $item
            if (Test-Path $srcItem) {
                Copy-Item $srcItem (Join-Path $stageApp $item) -Recurse -Force
            }
        }
        Compress-Archive -Path $stageApp -DestinationPath $zipPath -Force
    } finally {
        if (Test-Path $stageDir) { Remove-Item $stageDir -Recurse -Force -ErrorAction SilentlyContinue }
    }

    Write-Host ""
    Write-Host "打包完成！"
    Get-Item $exe, $zipPath | Select-Object FullName, @{N="SizeMB";E={[math]::Round($_.Length / 1MB, 2)}}, LastWriteTime | Format-Table -AutoSize
}
