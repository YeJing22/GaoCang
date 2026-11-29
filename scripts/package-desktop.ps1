$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$javaHome = "C:\Program Files\Android\Android Studio\jbr"
if (-not (Test-Path "$javaHome\bin\java.exe")) {
    throw "未找到 Android Studio 内置 JBR：$javaHome"
}
$env:JAVA_HOME = $javaHome

Write-Host "[1/5] 同步桌面端运行库 JAR..."
& .\gradlew.bat --offline :desktop:syncPortableJars
if ($LASTEXITCODE -ne 0) {
    & .\gradlew.bat :desktop:syncPortableJars
    if ($LASTEXITCODE -ne 0) { throw "Gradle 构建失败" }
}

$outDir = Join-Path $root "dist\GaoCang"
if (Test-Path $outDir) { Remove-Item $outDir -Recurse -Force }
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

Write-Host "[5/5] 生成绿色便携 ZIP 压缩包..."
$zipPath = Join-Path $root "dist\GaoCang-0.2.0-windows-portable.zip"
if (Test-Path $zipPath) { Remove-Item $zipPath -Force }
Compress-Archive -Path $outDir -DestinationPath $zipPath -Force

Write-Host ""
Write-Host "打包完成！"
Get-Item $exe, $zipPath | Select-Object FullName, @{N="SizeMB";E={[math]::Round($_.Length / 1MB, 2)}} | Format-Table -AutoSize
