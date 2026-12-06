#requires -version 5.1
<#
    JVM-level test runner for TeleFuckModule.

    Compiles the module together with fake org.telegram classes and a fake
    libxposed API 102 framework, then runs the assertions in TeleFuckHarness.
#>
[CmdletBinding()]
param(
    [string]$Jdk = "Z:\PortableApps\PortableApps\AndroidDev\jdk",
    [string]$Sdk = "Z:\PortableApps\PortableApps\AndroidDev\sdk",
    [string]$Platform = "android-36"
)

$ErrorActionPreference = "Stop"

function Fail([string]$message) {
    Write-Host "ERROR: $message" -ForegroundColor Red
    exit 1
}

$root = $PSScriptRoot
if (-not $root) {
    $root = Split-Path -Parent $MyInvocation.MyCommand.Definition
}
$project = Split-Path -Parent $root

# CI（GitHub Actions）没有本地默认路径：先把 Jdk/Sdk 指到环境变量，
# 否则下面的 Join-Path 会因为 "Z:" 盘不存在直接抛错。
if (-not (Test-Path -LiteralPath $Jdk)) {
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath $env:JAVA_HOME)) {
        $Jdk = $env:JAVA_HOME
    }
}
if (-not (Test-Path -LiteralPath $Sdk)) {
    foreach ($candidateSdk in @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME)) {
        if ($candidateSdk -and (Test-Path -LiteralPath $candidateSdk)) {
            $Sdk = $candidateSdk
            break
        }
    }
}

$javac = Join-Path $Jdk "bin\javac.exe"
$java = Join-Path $Jdk "bin\java.exe"
$androidJar = Join-Path $Sdk "platforms\$Platform\android.jar"
$libxposed = Join-Path $project "libs\libxposed-api-102.jar"

# CI（GitHub Actions）里没有本地默认路径：退到 JAVA_HOME / ANDROID_SDK_ROOT
if (-not (Test-Path -LiteralPath $javac) -and $env:JAVA_HOME) {
    $candidateJavac = Join-Path $env:JAVA_HOME "bin\javac.exe"
    if (Test-Path -LiteralPath $candidateJavac) {
        $Jdk = $env:JAVA_HOME
        $javac = $candidateJavac
        $java = Join-Path $Jdk "bin\java.exe"
    }
}
if (-not (Test-Path -LiteralPath $androidJar)) {
    foreach ($candidateSdk in @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME)) {
        if ($candidateSdk -and (Test-Path -LiteralPath (Join-Path $candidateSdk "platforms\$Platform\android.jar"))) {
            $Sdk = $candidateSdk
            $androidJar = Join-Path $Sdk "platforms\$Platform\android.jar"
            break
        }
    }
}

if (-not (Test-Path -LiteralPath $javac)) { Fail "javac not found: $javac" }
if (-not (Test-Path -LiteralPath $java)) { Fail "java not found: $java" }
if (-not (Test-Path -LiteralPath $androidJar)) { Fail "android.jar not found: $androidJar" }
if (-not (Test-Path -LiteralPath $libxposed)) { Fail "libxposed jar not found: $libxposed" }

$outDir = Join-Path $root "build-test"
if (Test-Path -LiteralPath $outDir) {
    Remove-Item -LiteralPath $outDir -Recurse -Force
}
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$sources = @(
    (Get-ChildItem -LiteralPath (Join-Path $project "app\src\main\java") -Recurse -Filter *.java |
        ForEach-Object { $_.FullName })
) + @(
    (Get-ChildItem -LiteralPath $root -Recurse -Filter *.java |
        Where-Object { $_.FullName -notlike "*\build-test\*" } |
        ForEach-Object { $_.FullName })
)

Write-Host "Compiling $($sources.Count) sources..."
$javacArgs = @(
    "-encoding", "UTF-8",
    "--release", "8",    "-nowarn",
    "-classpath", ($androidJar + ";" + $libxposed),
    "-d", $outDir
) + $sources
& $javac @javacArgs
if ($LASTEXITCODE -ne 0) {
    Fail "javac failed"
}

Write-Host "Running TeleFuckHarness..."
& $java @("-cp", ($outDir + ";" + $androidJar + ";" + $libxposed), "TeleFuckHarness")
if ($LASTEXITCODE -ne 0) {
    Fail "harness failed"
}

Write-Host ""
Write-Host "All JVM tests passed." -ForegroundColor Green
exit 0
