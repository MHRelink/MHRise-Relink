[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$signingDir = $env:RISE_SIGNING_DIR
$sdkPath = $env:ANDROID_SDK_ROOT
if (-not $signingDir -or -not $sdkPath) {
    throw 'Set RISE_SIGNING_DIR and ANDROID_SDK_ROOT first.'
}
$propertiesPath = Join-Path $signingDir 'keystore.properties'
$keystorePath = Join-Path $signingDir 'mhgu.keystore'
$ndkPath = Join-Path $sdkPath 'ndk\28.2.13676358'
$apksignerPath = Join-Path $sdkPath 'build-tools\35.0.0\apksigner.bat'
$gitCmd = (Get-Command git.exe -ErrorAction Stop).Source
$gitDir = Split-Path (Split-Path $gitCmd -Parent) -Parent
$bash = Join-Path $gitDir 'bin\bash.exe'
$cygpath = Join-Path $gitDir 'usr\bin\cygpath.exe'

foreach ($path in @($propertiesPath, $keystorePath, $ndkPath, $apksignerPath, $bash, $cygpath)) {
    if (-not (Test-Path -LiteralPath $path)) { throw "Required signing/build file is missing: $path" }
}

$properties = @{}
foreach ($line in [IO.File]::ReadAllLines($propertiesPath)) {
    $line = $line.Trim()
    if (-not $line -or $line.StartsWith('#') -or $line.StartsWith('!')) { continue }
    $separator = $line.IndexOf('=')
    if ($separator -lt 1) { throw 'Invalid signing properties file.' }
    $properties[$line.Substring(0, $separator).Trim()] = $line.Substring($separator + 1).Trim()
}
if (-not $properties.storePassword -or -not $properties.keyPassword -or
    -not $properties.keyAlias -or $properties.storePassword -ne $properties.keyPassword) {
    throw 'Signing properties are incomplete or use separate key and store passwords.'
}
if ([IO.Path]::GetFullPath($properties.storeFile) -ne [IO.Path]::GetFullPath($keystorePath)) {
    throw 'Signing properties point to a different keystore.'
}

$buildRoot = if ($env:RISE_BUILD_ROOT) { [IO.Path]::GetFullPath($env:RISE_BUILD_ROOT) } else { [IO.Path]::GetFullPath((Join-Path $root 'build')) }
$buildStamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$apkName = 'MHRise-Relink-v1.2.9-signed-' + $buildStamp + '.apk'
$apkPath = [IO.Path]::GetFullPath((Join-Path $buildRoot $apkName))
$stagePath = [IO.Path]::GetFullPath((Join-Path $buildRoot ('apk-stage-' + $buildStamp)))
if (-not $apkPath.StartsWith($buildRoot + [IO.Path]::DirectorySeparatorChar,
        [StringComparison]::OrdinalIgnoreCase)) {
    throw 'APK output must remain inside the repository build directory.'
}
if (Test-Path -LiteralPath $apkPath) { throw "Refusing to overwrite existing APK: $apkPath" }
if (-not $stagePath.StartsWith($buildRoot + [IO.Path]::DirectorySeparatorChar,
        [StringComparison]::OrdinalIgnoreCase)) {
    throw 'APK staging output must remain inside the repository build directory.'
}
if (Test-Path -LiteralPath $stagePath) { throw "Refusing to reuse existing staging directory: $stagePath" }
function ConvertTo-BashPath([string] $path, [string] $mode = '-m') {
    $result = & $cygpath $mode $path
    if ($LASTEXITCODE -ne 0) { throw 'Could not resolve a Git Bash path.' }
    return $result.Trim()
}

$names = @('ANDROID_HOME', 'ANDROID_SDK_ROOT', 'NDK_DIR', 'BUILD_ROOT', 'APK_OUT', 'APK_STAGE',
    'RELEASE', 'LUA_LAB', 'FFMPEG', 'KEYSTORE', 'KS_PASS', 'KEY_ALIAS', 'CMAKE_GENERATOR')
$previous = @{}
foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
try {
    $env:ANDROID_HOME = ConvertTo-BashPath $sdkPath
    $env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
    $env:NDK_DIR = ConvertTo-BashPath $ndkPath
    $env:BUILD_ROOT = ConvertTo-BashPath $buildRoot
    $env:APK_OUT = ConvertTo-BashPath $apkPath
    $env:APK_STAGE = ConvertTo-BashPath $stagePath
    $env:KEYSTORE = ConvertTo-BashPath $keystorePath
    $env:KS_PASS = $properties.storePassword
    $env:KEY_ALIAS = $properties.keyAlias
    $env:RELEASE = '1'
    $env:LUA_LAB = '1'
    $env:FFMPEG = '1'
    $env:CMAKE_GENERATOR = 'Ninja'
    $repoPosix = ConvertTo-BashPath $root '-u'
    $repoPosix = $repoPosix.Replace("'", "'\''")
    & $bash -lc "cd '$repoPosix' && ./tools/build_apk.sh"
    if ($LASTEXITCODE -ne 0) { throw 'Signed APK build failed; see the build log reported above.' }
    $signatureOutput = & $apksignerPath verify --print-certs $apkPath 2>&1
    if ($LASTEXITCODE -ne 0) { throw 'Could not verify the signed APK.' }
    $fingerprint = [regex]::Match(($signatureOutput -join "`n"),
        'Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F:]+)')
    if (-not $fingerprint.Success -or
        ($fingerprint.Groups[1].Value -replace ':', '').ToLowerInvariant() -cne
        '773546b88c066a7d5cb4c951a3d27b5a6968fbffe2514a0553bfde396e2f57ad') {
        throw 'APK signer does not match the canonical MHGU signing certificate.'
    }
    Write-Output 'APK signature verified against the canonical MHGU certificate.'
} finally {
    foreach ($name in $names) {
        if ($null -eq $previous[$name]) {
            Remove-Item "Env:\$name" -ErrorAction SilentlyContinue
        } else {
            [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process')
        }
    }
}
