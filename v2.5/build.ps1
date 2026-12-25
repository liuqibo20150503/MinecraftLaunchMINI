[CmdletBinding()]
param(
    [switch]$Test,
    [switch]$Run,
    [switch]$Jar
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$libs = @(
    (Join-Path $root "lib\gson-2.10.1.jar"),
    (Join-Path $root "lib\flatlaf-3.4.1.jar")
)
$classpath = ($libs -join ";")
$classes = Join-Path $root "out\classes"
$testClasses = Join-Path $root "out\test-classes"

function Invoke-Javac {
    param(
        [string[]]$Sources,
        [string]$Destination,
        [string]$CompileClassPath = $classpath
    )
    if (Test-Path -LiteralPath $Destination) {
        Remove-Item -LiteralPath $Destination -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $Destination | Out-Null
    & javac --release 17 -encoding UTF-8 -cp $CompileClassPath -d $Destination $Sources
    if ($LASTEXITCODE -ne 0) {
        throw "javac failed with exit code $LASTEXITCODE"
    }
}

Write-Host "==> Compiling main sources"
$mainSources = Get-ChildItem (Join-Path $root "src") -Recurse -Filter *.java |
    ForEach-Object { $_.FullName }
Invoke-Javac -Sources $mainSources -Destination $classes

if ($Test) {
    Write-Host "==> Compiling tests"
    $testSources = Get-ChildItem (Join-Path $root "test") -Recurse -Filter *.java |
        ForEach-Object { $_.FullName }
    Invoke-Javac -Sources $testSources -Destination $testClasses `
        -CompileClassPath "$classes;$classpath"
    Write-Host "==> Running tests"
    & java -cp "$classes;$testClasses;$classpath" mini.launcher.TestRunner
    if ($LASTEXITCODE -ne 0) {
        throw "test suite failed with exit code $LASTEXITCODE"
    }
}

if ($Jar) {
    Write-Host "==> Building MinecraftLaunchMINI.jar (needs lib/)"
    $manifestDir = Join-Path $root "out"
    New-Item -ItemType Directory -Force -Path $manifestDir | Out-Null
    $manifest = Join-Path $manifestDir "MANIFEST.MF"
    @(
        "Manifest-Version: 1.0"
        "Main-Class: mini.launcher.Main"
        "Class-Path: lib/gson-2.10.1.jar lib/flatlaf-3.4.1.jar"
        ""
    ) | Set-Content -LiteralPath $manifest -Encoding ASCII
    & jar --create --file (Join-Path $root "MinecraftLaunchMINI.jar") `
        --manifest $manifest -C $classes .
    if ($LASTEXITCODE -ne 0) {
        throw "jar failed with exit code $LASTEXITCODE"
    }
    Write-Host "    MinecraftLaunchMINI.jar"

    Write-Host "==> Building MinecraftLaunchMINI-standalone.jar (dependencies inside)"
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $fat = Join-Path $root "out\fat"
    if (Test-Path -LiteralPath $fat) {
        Remove-Item -LiteralPath $fat -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $fat | Out-Null
    Copy-Item -Path (Join-Path $classes "*") -Destination $fat -Recurse -Force
    foreach ($lib in $libs) {
        $unpack = Join-Path $root ("out\unpack-" + [System.IO.Path]::GetFileNameWithoutExtension($lib))
        if (Test-Path -LiteralPath $unpack) {
            Remove-Item -LiteralPath $unpack -Recurse -Force
        }
        [System.IO.Compression.ZipFile]::ExtractToDirectory($lib, $unpack)
        Copy-Item -Path (Join-Path $unpack "*") -Destination $fat -Recurse -Force
        Remove-Item -LiteralPath $unpack -Recurse -Force
    }
    # Our manifest replaces the ones from the dependencies; module-info is
    # meaningless on the classpath.
    Remove-Item -LiteralPath (Join-Path $fat "META-INF\MANIFEST.MF") -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath (Join-Path $fat "module-info.class") -Force -ErrorAction SilentlyContinue
    $fatManifest = Join-Path $manifestDir "MANIFEST-standalone.MF"
    @(
        "Manifest-Version: 1.0"
        "Main-Class: mini.launcher.Main"
        ""
    ) | Set-Content -LiteralPath $fatManifest -Encoding ASCII
    & jar --create --file (Join-Path $root "MinecraftLaunchMINI-standalone.jar") `
        --manifest $fatManifest -C $fat .
    if ($LASTEXITCODE -ne 0) {
        throw "standalone jar failed with exit code $LASTEXITCODE"
    }
    Write-Host "    MinecraftLaunchMINI-standalone.jar"
}

if ($Run) {
    Write-Host "==> Starting launcher"
    & java -cp "$classes;$classpath" mini.launcher.Main
}

Write-Host "Done."
