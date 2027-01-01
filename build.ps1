[CmdletBinding()]
param(
    [Parameter(Mandatory)] [string] $Jdk,
    [Parameter(Mandatory)] [string] $AndroidJar,
    [Parameter(Mandatory)] [string] $BuildTools,
    [Parameter(Mandatory)] [string] $XposedApiJar
)

$ErrorActionPreference = 'Stop'

function Invoke-BuildTool {
    param([Parameter(Mandatory)] [string] $Tool, [string[]] $Arguments)
    & $Tool @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "$Tool exited with code $LASTEXITCODE"
    }
}

$Jdk = (Resolve-Path -LiteralPath $Jdk).Path
$AndroidJar = (Resolve-Path -LiteralPath $AndroidJar).Path
$BuildTools = (Resolve-Path -LiteralPath $BuildTools).Path
$XposedApiJar = (Resolve-Path -LiteralPath $XposedApiJar).Path
$java = Join-Path $Jdk 'bin\java.exe'
$javac = Join-Path $Jdk 'bin\javac.exe'
$keytool = Join-Path $Jdk 'bin\keytool.exe'
$aapt2 = Join-Path $BuildTools 'aapt2.exe'
$zipalign = Join-Path $BuildTools 'zipalign.exe'
$d8 = Join-Path $BuildTools 'lib\d8.jar'
$apksigner = Join-Path $BuildTools 'lib\apksigner.jar'
$src = Join-Path $PSScriptRoot 'src\main'
$manifest = Join-Path $src 'AndroidManifest.xml'
$version = ([xml](Get-Content -Raw -LiteralPath $manifest)).DocumentElement.GetAttribute(
    'versionName', 'http://schemas.android.com/apk/res/android')
$apkName = "BluetoothCallMedia-$version.apk"
$work = Join-Path ([IO.Path]::GetTempPath()) ("bt-call-media-" + [guid]::NewGuid())
$dist = Join-Path $PSScriptRoot 'dist'
$keyDir = Join-Path $env:LOCALAPPDATA 'BluetoothCallMedia'
$key = Join-Path $keyDir 'debug.p12'

try {
    $classes = Join-Path $work 'classes'
    $dex = Join-Path $work 'dex'
    New-Item -ItemType Directory -Force $classes, $dex, $dist, $keyDir | Out-Null
    $sourceFiles = @(Get-ChildItem -LiteralPath (Join-Path $src 'java') -Filter '*.java' -Recurse |
        Select-Object -ExpandProperty FullName)
    Invoke-BuildTool $javac (@('--release', '8', '-encoding', 'UTF-8', '-Xlint:-options', '-classpath', "$AndroidJar;$XposedApiJar",
        '-d', $classes) + $sourceFiles)
    $classFiles = @(Get-ChildItem -LiteralPath $classes -Filter '*.class' -Recurse |
        Select-Object -ExpandProperty FullName)
    Invoke-BuildTool $java (@('-cp', $d8, 'com.android.tools.r8.D8', '--min-api', '31', '--lib', $AndroidJar,
        '--classpath', $XposedApiJar, '--output', $dex) + $classFiles)

    $resources = Join-Path $work 'resources.zip'
    $unsigned = Join-Path $work 'unsigned.apk'
    $aligned = Join-Path $work 'aligned.apk'
    Invoke-BuildTool $aapt2 @('compile', '--dir', (Join-Path $src 'res'), '-o', $resources)
    Invoke-BuildTool $aapt2 @('link', '-I', $AndroidJar, '--manifest',
        $manifest, '-A', (Join-Path $src 'assets'),
        '-o', $unsigned, $resources)
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::Open($unsigned, [IO.Compression.ZipArchiveMode]::Update)
    try {
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $archive, (Join-Path $dex 'classes.dex'), 'classes.dex') | Out-Null
    } finally {
        $archive.Dispose()
    }
    Invoke-BuildTool $zipalign @('-f', '4', $unsigned, $aligned)

    if (!(Test-Path -LiteralPath $key)) {
        Invoke-BuildTool $keytool @('-genkeypair', '-keystore', $key, '-storetype', 'PKCS12',
            '-storepass', 'android', '-alias', 'androiddebugkey', '-keyalg', 'RSA',
            '-keysize', '2048', '-validity', '10000', '-dname', 'CN=BluetoothCallMedia Debug')
    }
    $signed = Join-Path $work $apkName
    Invoke-BuildTool $java @('-jar', $apksigner, 'sign', '--ks', $key,
        '--ks-key-alias', 'androiddebugkey', '--ks-pass', 'pass:android',
        '--v4-signing-enabled', 'false', '--out', $signed, $aligned)
    Invoke-BuildTool $java @('-jar', $apksigner, 'verify', '--verbose', $signed)
    Invoke-BuildTool $zipalign @('-c', '4', $signed)
    $apk = Join-Path $dist $apkName
    Copy-Item -LiteralPath $signed -Destination $apk -Force
    Get-Item -LiteralPath $apk
} finally {
    if (Test-Path -LiteralPath $work) {
        $resolved = (Resolve-Path -LiteralPath $work).Path
        if ($resolved -eq $work) { Remove-Item -LiteralPath $resolved -Recurse -Force }
    }
}
