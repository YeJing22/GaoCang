param (
    [string]$Tests = "*Doctor*Ui*",
    [switch]$Offline,
    [switch]$Info
)
$ErrorActionPreference = "Stop"
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot "..\..")).Path
$originalJava = $env:JAVA_HOME
$originalPath = $env:Path
Push-Location -LiteralPath $root
try {
    if (-not $env:JAVA_HOME -and (Test-Path -LiteralPath "D:\dev\jdk-21\bin\java.exe")) {
        $env:JAVA_HOME = "D:\dev\jdk-21"
        $env:Path = "$env:JAVA_HOME\bin;$env:Path"
    }
    $options = @("--console=plain", "--project-cache-dir", ".tmp/doctor-qa/project-cache",
        "-I", "tools/doctor-qa/check.gradle", ":app:testDebugUnitTest", "--tests", $Tests, "--rerun")
    if ($Offline) { $options += "--offline" }
    if ($Info) { $options += "--info" }
    & ".\gradlew.bat" @options
    if ($LASTEXITCODE -ne 0) { throw "Doctor UI verification failed ($LASTEXITCODE)" }
} finally {
    $env:JAVA_HOME = $originalJava
    $env:Path = $originalPath
    Pop-Location
}
