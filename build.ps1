#requires -version 5.1
<#
    Tele-Fuck - LSPosed (libxposed API 102) module build script.

    Does not use Gradle. Pipeline:
        aapt2 compile -> aapt2 link -> javac -> d8 -> zip dex/metadata
        -> zipalign -> apksigner sign

    Requirements (all present in Z:\PortableApps\PortableApps\AndroidDev):
        - JDK 17 (javac, keytool)
        - Android SDK build-tools (aapt2, d8, zipalign, apksigner)
        - Android platform android-36 (android.jar)
        - libs/libxposed-api-102.jar (compileOnly API, already in repo)

    Usage:
        powershell -ExecutionPolicy Bypass -File .\build.ps1
        powershell -ExecutionPolicy Bypass -File .\build.ps1 -Sdk "D:\Android\sdk" -BuildTools "35.0.0"
#>
[CmdletBinding()]
param(
    [string]$Jdk = "Z:\PortableApps\PortableApps\AndroidDev\jdk",
    [string]$Sdk = "Z:\PortableApps\PortableApps\AndroidDev\sdk",
    [string]$BuildTools = "36.0.0",
    [string]$Platform = "android-36",
    [string]$KeyAlias = "telefuck",
    [string]$StorePass = "telefuck",
    [string]$KeyPass = "telefuck",
    [switch]$SkipSign,
    [switch]$BumpRevision
)

$ErrorActionPreference = "Stop"

$root = $PSScriptRoot
if (-not $root) {
    $root = Split-Path -Parent $MyInvocation.MyCommand.Definition
}
# Local signing config (keys\signing.properties, git-ignored): overrides the defaults above.
$signingProps = Join-Path $root "keys\signing.properties"
if (Test-Path -LiteralPath $signingProps) {
    foreach ($line in Get-Content -LiteralPath $signingProps -Encoding UTF8) {
        $trimmed = $line.Trim()
        if (-not $trimmed -or $trimmed.StartsWith("#")) { continue }
        $idxEq = $trimmed.IndexOf("=")
        if ($idxEq -lt 1) { continue }
        $k = $trimmed.Substring(0, $idxEq).Trim()
        $v = $trimmed.Substring($idxEq + 1).Trim()
        if ($k -eq "alias") { $KeyAlias = $v }
        elseif ($k -eq "storePass") { $StorePass = $v }
        elseif ($k -eq "keyPass") { $KeyPass = $v }
    }
    Write-Host "    Signing key: $KeyAlias (from keys\signing.properties)" -ForegroundColor DarkGray
}

function Fail([string]$message) {
    Write-Host ""
    Write-Host "ERROR: $message" -ForegroundColor Red
    exit 1
}

function Info([string]$message) {
    Write-Host ""
    Write-Host "==> $message" -ForegroundColor Cyan
}

function Require([string]$path, [string]$label) {
    if (-not (Test-Path -LiteralPath $path)) {
        Fail "$label not found: $path"
    }
}

function Run([string]$exe, [string[]]$arguments, [string]$label) {
    Write-Host "    $label" -ForegroundColor DarkGray
    & $exe @arguments
    if ($LASTEXITCODE -ne 0) {
        Fail "$label failed (exit code $LASTEXITCODE)"
    }
}

# ---------------------------------------------------------------------------
# Resolve toolchain
# ---------------------------------------------------------------------------
Info "Toolchain"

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

if (-not (Test-Path -LiteralPath (Join-Path $Jdk "bin\javac.exe"))) {
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME "bin\javac.exe"))) {
        $Jdk = $env:JAVA_HOME
    } else {
        Fail "JDK not found at '$Jdk'. Pass -Jdk <path to JDK 17>."
    }
}

$btDir = Join-Path $Sdk "build-tools\$BuildTools"
if (-not (Test-Path -LiteralPath (Join-Path $btDir "aapt2.exe"))) {
    $sdkCandidates = @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME)
    $found = $false
    foreach ($candidate in $sdkCandidates) {
        if ($candidate -and (Test-Path -LiteralPath (Join-Path $candidate "build-tools\$BuildTools\aapt2.exe"))) {
            $Sdk = $candidate
            $btDir = Join-Path $Sdk "build-tools\$BuildTools"
            $found = $true
            break
        }
    }
    if (-not $found) {
        Fail "Android build-tools $BuildTools not found under '$Sdk'. Pass -Sdk <path> [-BuildTools <ver>]."
    }
}

$javac = Join-Path $Jdk "bin\javac.exe"
$keytool = Join-Path $Jdk "bin\keytool.exe"
$androidJar = Join-Path $Sdk "platforms\$Platform\android.jar"
$aapt2 = Join-Path $btDir "aapt2.exe"
$d8 = Join-Path $btDir "d8.bat"
$zipalign = Join-Path $btDir "zipalign.exe"
$apksigner = Join-Path $btDir "apksigner.bat"

Require $javac "javac"
Require $androidJar "android.jar"
Require $aapt2 "aapt2"
Require $d8 "d8"
Require $zipalign "zipalign"
Require $apksigner "apksigner"

$env:JAVA_HOME = $Jdk
$env:PATH = (Join-Path $Jdk "bin") + ";" + $env:PATH

Write-Host "    JDK        : $Jdk"
Write-Host "    SDK        : $Sdk"
Write-Host "    BuildTools : $BuildTools"
Write-Host "    Platform   : $Platform"

# ---------------------------------------------------------------------------
# Layout
# ---------------------------------------------------------------------------
$appDir = Join-Path $root "app"
$mainDir = Join-Path $appDir "src\main"
$resDir = Join-Path $mainDir "res"
$javaDir = Join-Path $mainDir "java"
$manifestPath = Join-Path $mainDir "AndroidManifest.xml"
$xposedDir = Join-Path $mainDir "resources\META-INF\xposed"
$libApi = Join-Path $root "libs\libxposed-api-102.jar"
$buildDir = Join-Path $root "build"
$outDir = Join-Path $root "out"

Require $manifestPath "AndroidManifest.xml"
Require $resDir "res directory"
Require $javaDir "java sources"
Require $libApi "libxposed API jar"

$manifestText = [IO.File]::ReadAllText($manifestPath)

# ---------------------------------------------------------------------------
# Version: versionName = <highest supported Telegram version>-<revision>
#          versionCode = telegramVersionCode * 100 + revision
# version.properties is the single source of truth; AndroidManifest.xml is
# kept in sync automatically. Use -BumpRevision for module-only updates.
# ---------------------------------------------------------------------------
$versionPropertiesPath = Join-Path $root "version.properties"
Require $versionPropertiesPath "version.properties"

$versionProps = @{}
foreach ($line in [IO.File]::ReadAllLines($versionPropertiesPath)) {
    $trimmed = $line.Trim()
    if ($trimmed.Length -eq 0 -or $trimmed.StartsWith("#")) { continue }
    $separator = $trimmed.IndexOf("=")
    if ($separator -lt 0) { continue }
    $versionProps[$trimmed.Substring(0, $separator).Trim()] = $trimmed.Substring($separator + 1).Trim()
}
foreach ($requiredKey in @("telegramVersion", "telegramVersionCode", "revision")) {
    if (-not $versionProps.ContainsKey($requiredKey)) {
        Fail "version.properties missing '$requiredKey'"
    }
    if ([string]::IsNullOrWhiteSpace($versionProps[$requiredKey])) {
        Fail "version.properties '$requiredKey' is empty"
    }
}

$revision = 0
if (-not [int]::TryParse($versionProps["revision"], [ref]$revision) -or $revision -lt 1) {
    Fail "version.properties revision must be an integer >= 1"
}
$telegramVersionCode = 0L
if (-not [long]::TryParse($versionProps["telegramVersionCode"], [ref]$telegramVersionCode) -or $telegramVersionCode -le 0) {
    Fail "version.properties telegramVersionCode must be a positive integer"
}

if ($BumpRevision) {
    $revision++
    $versionProps["revision"] = [string]$revision
    $propertiesText = @(
        "# Tele-Fuck module version (single source of truth).",
        "# versionName = <telegramVersion>-<revision>",
        "# versionCode = telegramVersionCode * 100 + revision",
        ("telegramVersion=" + $versionProps["telegramVersion"]),
        ("telegramVersionCode=" + $versionProps["telegramVersionCode"]),
        ("revision=" + $revision)
    ) -join "`r`n"
    $propertiesText = $propertiesText + "`r`n"
    [IO.File]::WriteAllText($versionPropertiesPath, $propertiesText, (New-Object Text.UTF8Encoding($false)))
    if ([IO.File]::ReadAllText($versionPropertiesPath) -ne $propertiesText) {
        Fail "failed to write version.properties"
    }
    Write-Host "    revision bumped to $revision" -ForegroundColor Yellow
}

$versionName = $versionProps["telegramVersion"] + "-" + $revision
$versionCode = $telegramVersionCode * 100 + $revision
if ($versionCode -gt [int]::MaxValue) {
    Fail "computed versionCode overflow: $versionCode"
}

$syncedManifest = [regex]::Replace($manifestText, 'android:versionCode="\d+"', 'android:versionCode="' + $versionCode + '"')
$syncedManifest = [regex]::Replace($syncedManifest, 'android:versionName="[^"]*"', 'android:versionName="' + $versionName + '"')
if ($syncedManifest -ne $manifestText) {
    [IO.File]::WriteAllText($manifestPath, $syncedManifest, (New-Object Text.UTF8Encoding($false)))
    Write-Host "    AndroidManifest.xml version attributes synced" -ForegroundColor DarkGray
}

Write-Host "    Version    : $versionName ($versionCode)"
Write-Host "    Supported  : Telegram 13.2.1 - 13.4.4 (unminified)"

# ---------------------------------------------------------------------------
# Clean
# ---------------------------------------------------------------------------
Info "Clean build directory"
if (Test-Path -LiteralPath $buildDir) {
    Remove-Item -LiteralPath $buildDir -Recurse -Force
}
$classesDir = Join-Path $buildDir "classes"
$dexDir = Join-Path $buildDir "dex"
$genDir = Join-Path $buildDir "gen"
New-Item -ItemType Directory -Force -Path $buildDir, $classesDir, $dexDir, $genDir, $outDir | Out-Null
Write-Host "    $buildDir"

# ---------------------------------------------------------------------------
# 1. Resources
# ---------------------------------------------------------------------------
# ---------------------------------------------------------------------------
# 0.5 Changelog -> res/raw/changelog.txt (single source: repo root CHANGELOG.md)
# ---------------------------------------------------------------------------
$changelogMd = Join-Path $root "CHANGELOG.md"
if (Test-Path -LiteralPath $changelogMd) {
    $rawDir = Join-Path $resDir "raw"
    if (-not (Test-Path -LiteralPath $rawDir)) {
        New-Item -ItemType Directory -Force -Path $rawDir | Out-Null
    }
    Copy-Item -LiteralPath $changelogMd -Destination (Join-Path $rawDir "changelog.txt") -Force
    Write-Host "    CHANGELOG.md -> res/raw/changelog.txt" -ForegroundColor DarkGray
}

Info "Compile resources"
$resZip = Join-Path $buildDir "res.zip"
$aapt2CompileArgs = @("compile", "--dir", $resDir, "-o", $resZip)
Run $aapt2 $aapt2CompileArgs "aapt2 compile"

Info "Link resources"
$baseApk = Join-Path $buildDir "base.apk"
$aapt2LinkArgs = @(
    "link",
    "-o", $baseApk,
    "-I", $androidJar,
    "--manifest", $manifestPath,
    "-R", $resZip,
    "--java", $genDir,
    "--auto-add-overlay"
)
Run $aapt2 $aapt2LinkArgs "aapt2 link"

# ---------------------------------------------------------------------------
# 2. Java -> class files
# ---------------------------------------------------------------------------
Info "Compile Java sources"
$sources = @(Get-ChildItem -LiteralPath $javaDir -Recurse -Filter *.java | ForEach-Object { $_.FullName })
if ($sources.Count -eq 0) {
    Fail "no .java files under $javaDir"
}
# --release 8 lets javac emit invokedynamic for lambdas (d8 desugars it later).
# Android's android.jar has no java.lang.invoke.LambdaMetafactory, so -bootclasspath
# cannot be used together with lambdas here.
$javacBaseArgs = @(
    "-encoding", "UTF-8",
    "--release", "8",
    "-nowarn",
    "-classpath", ($androidJar + ";" + $libApi),
    "-d", $classesDir
)
$javacArgs = $javacBaseArgs + $sources
Run $javac $javacArgs ("javac ({0} files)" -f $sources.Count)

# ---------------------------------------------------------------------------
# 3. dex
# ---------------------------------------------------------------------------
Info "Dex (d8)"
$classFiles = @(Get-ChildItem -LiteralPath $classesDir -Recurse -Filter *.class | ForEach-Object { $_.FullName })
if ($classFiles.Count -eq 0) {
    Fail "no .class files produced"
}
# Too many class files for the 32K Windows command line: pack them into a jar first.
$jar = Join-Path (Split-Path -Parent $javac) "jar.exe"
Require $jar "jar"
$classesJar = Join-Path $buildDir "classes.jar"
if (Test-Path -LiteralPath $classesJar) {
    Remove-Item -LiteralPath $classesJar -Force
}
Run $jar @("cMf", $classesJar, "-C", $classesDir, ".") ("jar ({0} classes)" -f $classFiles.Count)
$d8Args = @("--release", "--min-api", "26", "--lib", $androidJar, "--output", $dexDir, $classesJar)
Run $d8 $d8Args "d8"

$dexFile = Join-Path $dexDir "classes.dex"
Require $dexFile "classes.dex"

# ---------------------------------------------------------------------------
# 4. Package APK (aapt2 output + dex + META-INF/xposed)
# ---------------------------------------------------------------------------
Info "Package APK"
$unsignedApk = Join-Path $buildDir "unsigned.apk"
Copy-Item -LiteralPath $baseApk -Destination $unsignedApk -Force

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$zip = [IO.Compression.ZipFile]::Open($unsignedApk, [IO.Compression.ZipArchiveMode]::Update)
try {
    $entries = @(
        @{ Path = $dexFile; Name = "classes.dex" },
        @{ Path = (Join-Path $xposedDir "module.prop"); Name = "META-INF/xposed/module.prop" },
        @{ Path = (Join-Path $xposedDir "java_init.list"); Name = "META-INF/xposed/java_init.list" },
        @{ Path = (Join-Path $xposedDir "scope.list"); Name = "META-INF/xposed/scope.list" }
    )
    foreach ($entry in $entries) {
        Require $entry.Path $entry.Name
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $zip, $entry.Path, $entry.Name, [IO.Compression.CompressionLevel]::Optimal) | Out-Null
        Write-Host ("    + " + $entry.Name) -ForegroundColor DarkGray
    }
} finally {
    $zip.Dispose()
}

# ---------------------------------------------------------------------------
# 5. zipalign
# ---------------------------------------------------------------------------
Info "zipalign"
$alignedApk = Join-Path $buildDir "aligned.apk"
$zipalignArgs = @("-f", "-p", "4", $unsignedApk, $alignedApk)
Run $zipalign $zipalignArgs "zipalign"

# ---------------------------------------------------------------------------
# 6. Sign
# ---------------------------------------------------------------------------
if ($SkipSign) {
    Info "SkipSign set - unsigned aligned APK"
    Write-Host "    $alignedApk"
    exit 0
}

Info "Sign"
$keyStore = Join-Path $root "keys\telefuck.keystore"
if (-not (Test-Path -LiteralPath $keyStore)) {
    Write-Host "    generating keystore: $keyStore" -ForegroundColor DarkGray
    $keytoolArgs = @(
        "-genkeypair",
        "-keystore", $keyStore,
        "-storetype", "PKCS12",
        "-alias", $KeyAlias,
        "-keyalg", "RSA",
        "-keysize", "2048",
        "-validity", "10000",
        "-storepass", $StorePass,
        "-keypass", $KeyPass,
        "-dname", "CN=Tele-Fuck, OU=TeleFuck, O=TeleFuck, L=CN, ST=CN, C=CN"
    )
    Run $keytool $keytoolArgs "keytool"
}

$outApk = Join-Path $outDir ("Tele-Fuck-" + $versionName + ".apk")
if (Test-Path -LiteralPath $outApk) {
    Remove-Item -LiteralPath $outApk -Force
}
$apksignerArgs = @(
    "sign",
    "--ks", $keyStore,
    "--ks-key-alias", $KeyAlias,
    "--ks-pass", ("pass:" + $StorePass),
    "--key-pass", ("pass:" + $KeyPass),
    "--min-sdk-version", "26",
    "--v4-signing-enabled", "false",
    "--out", $outApk,
    $alignedApk
)
Run $apksigner $apksignerArgs "apksigner sign"

# ---------------------------------------------------------------------------
# 7. Verify
# ---------------------------------------------------------------------------
Info "Verify"
$verifyArgs = @("verify", "--print-certs", $outApk)
Run $apksigner $verifyArgs "apksigner verify"

Write-Host ""
Write-Host "APK: $outApk" -ForegroundColor Green
Write-Host ("Size: " + [math]::Round((Get-Item -LiteralPath $outApk).Length / 1024.0, 1) + " KB") -ForegroundColor Green

Write-Host ""
Write-Host "Manifest summary:" -ForegroundColor Cyan
& $aapt2 dump badging $outApk | Select-Object -First 6

Write-Host ""
Write-Host "Xposed entries:" -ForegroundColor Cyan
$verifyZip = [IO.Compression.ZipFile]::OpenRead($outApk)
try {
    $verifyZip.Entries |
        Where-Object { $_.FullName -like "META-INF/xposed/*" -or $_.FullName -eq "classes.dex" } |
        Sort-Object FullName |
        ForEach-Object { Write-Host ("    {0}  ({1} bytes)" -f $_.FullName, $_.Length) }
} finally {
    $verifyZip.Dispose()
}

$hash = (Get-FileHash -LiteralPath $outApk -Algorithm SHA256).Hash.ToLowerInvariant()
$hashFile = $outApk + ".sha256"
Set-Content -LiteralPath $hashFile -Value ($hash + "  " + (Split-Path -Leaf $outApk)) -Encoding ASCII
Write-Host ""
Write-Host ("SHA-256: " + $hash) -ForegroundColor Green
Write-Host ("Hash file: " + $hashFile) -ForegroundColor Green

exit 0
