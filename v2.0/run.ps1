$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$classes = Join-Path $root "out\classes"
if (-not (Test-Path (Join-Path $classes "mini\launcher\Main.class"))) {
    Write-Host "Not built yet; run .\build.ps1 first."
    exit 1
}
& java -cp "$classes;$root\lib\*" mini.launcher.Main @args
