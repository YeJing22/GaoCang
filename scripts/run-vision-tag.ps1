param(
    [string]$Vault = "D:\ArtVault",
    [string]$ModelDir = "D:\ArtVault\Models\wd-eva02-large-tagger-v3",
    [double]$Threshold = 0.35,
    [int]$Limit = 0,
    [switch]$Rebuild,
    [switch]$Cpu
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$venvPy = Join-Path $scriptDir ".venv-vision\Scripts\python.exe"
$py = if (Test-Path $venvPy) { $venvPy } else { "python" }

$argsList = @(
    (Join-Path $scriptDir "vision_tag.py"),
    "--vault", $Vault,
    "--model-dir", $ModelDir,
    "--threshold", "$Threshold"
)
if ($Limit -gt 0) { $argsList += @("--limit", "$Limit") }
if ($Rebuild) { $argsList += "--rebuild" }
if ($Cpu) { $argsList += "--cpu" }

& $py @argsList
exit $LASTEXITCODE
