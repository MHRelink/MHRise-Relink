param(
    [string]$Out = '',
    [string]$Jdk = $env:JAVA_HOME,
    [string]$AndroidJar = '',
    [string]$ArchiveJar = ''
)
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
if (-not $Out) { $Out = Join-Path $root 'build/test-output/mhrise-optional-20261204/java-no-modules' }
$Out = [IO.Path]::GetFullPath($Out)
if (-not $ArchiveJar) { $ArchiveJar = Join-Path $root 'build/apk/mod-archive.jar' }
if (-not $Jdk) { throw 'Set JAVA_HOME or pass -Jdk.' }
if (-not $AndroidJar) {
    if (-not $env:ANDROID_SDK_ROOT) { throw 'Set ANDROID_SDK_ROOT or pass -AndroidJar.' }
    $AndroidJar = Join-Path $env:ANDROID_SDK_ROOT 'platforms/android-33/android.jar'
}
$javac = Join-Path $Jdk 'bin/javac.exe'
$java = Join-Path $Jdk 'bin/java.exe'
foreach ($path in @($javac, $java, $AndroidJar, $ArchiveJar)) {
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { throw "Required existing dependency missing: $path" }
}

# Every run gets new class directories so a removed module can never survive as an old .class.
$run = Join-Path $Out ('run-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '-' + [Guid]::NewGuid().ToString('N').Substring(0, 6))
New-Item -ItemType Directory -Force -Path $run | Out-Null
$oldTemp, $oldTmp = $env:TEMP, $env:TMP
$env:TEMP = $run
$env:TMP = $run
$utf8 = New-Object Text.UTF8Encoding($false)
$core = @(Get-ChildItem -LiteralPath (Join-Path $root 'android/java') -Filter '*.java' -Recurse |
    Where-Object { $_.FullName -notmatch '[/\\]tests[/\\]' } | ForEach-Object { $_.FullName })
$directories = @(Get-ChildItem -LiteralPath (Join-Path $root 'modules') -Directory | Sort-Object Name)
$moduleSources = @{}
foreach ($directory in $directories) {
    $moduleSources[$directory.Name] = @(Get-ChildItem -LiteralPath $directory.FullName -Filter '*.java' -Recurse |
        Where-Object { $_.FullName -notmatch '[/\\]tests[/\\]' } | ForEach-Object { $_.FullName })
}
if ($core.Count -eq 0 -or $directories.Count -eq 0) { throw 'Core and optional module sources must both exist.' }
$scenarios = @([pscustomobject]@{ name = 'baseline'; excluded = @() })
$scenarios += @($directories | ForEach-Object { [pscustomobject]@{ name = ('without-' + $_.Name); excluded = @($_.Name) } })
$scenarios += [pscustomobject]@{ name = 'without-all'; excluded = @($directories.Name) }
$results = @()
try {
    foreach ($scenario in $scenarios) {
        $sceneFallback = $scenario.name -eq 'without-action_bars' -and $moduleSources.ContainsKey('scene_layout')
        $caseOut = Join-Path $run $scenario.name
        $classes = Join-Path $caseOut 'classes'
        New-Item -ItemType Directory -Force -Path $classes | Out-Null
        $sources = @($core)
        foreach ($directory in $directories) {
            if ($directory.Name -notin $scenario.excluded) { $sources += $moduleSources[$directory.Name] }
        }
        $sources += Join-Path $PSScriptRoot 'RiseHudEditorTest.java'
        if ($scenario.name -in @('without-action_bars', 'without-all')) {
            $sources += Join-Path $PSScriptRoot 'ControlsActionBarsTest.java'
        }
        if ($sceneFallback) {
            $sources += Join-Path $root 'modules/scene_layout/tests/RiseSceneLayoutSnapshotTest.java'
        }
        if ($scenario.name -eq 'without-all') { $sources += Join-Path $PSScriptRoot 'RiseOptionalModulesAbsentTest.java' }
        $sources += Join-Path $PSScriptRoot 'OptionalConversionModulesTest.java'
        if ($scenario.name -eq 'baseline') {
            $sources += Join-Path $root 'modules/power_hud/tests/PowerHudCalculationTest.java'
        }
        $argFile = Join-Path $caseOut 'javac.args'
        $classpath = $AndroidJar + ';' + $ArchiveJar
        $arguments = @('-encoding', 'UTF-8', '-cp', ('"' + $classpath.Replace('\', '/') + '"'), '-d', ('"' + $classes.Replace('\', '/') + '"'))
        $arguments += @($sources | ForEach-Object { '"' + $_.Replace('\', '/') + '"' })
        [IO.File]::WriteAllLines($argFile, [string[]]$arguments, $utf8)
        $watch = [Diagnostics.Stopwatch]::StartNew()
        $nativeErrorPreference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'  # javac's deprecation note is stderr, not a compile failure
            & $javac "@$argFile" *> (Join-Path $caseOut 'javac.log')
            $exitCode = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $nativeErrorPreference
        }
        $watch.Stop()
        $record = [ordered]@{ name = $scenario.name; excluded = @($scenario.excluded); sources = $sources.Count; compileExit = $exitCode; seconds = [Math]::Round($watch.Elapsed.TotalSeconds, 2); directory = $caseOut }
        if ($exitCode -eq 0) {
            & $java "-Djava.io.tmpdir=$run" -cp ($classes + ';' + $classpath) 'io.github.iamwilmar.mhriseport.RiseHudEditorTest' *> (Join-Path $caseOut 'hud-editor.log')
            $record.hudExit = $LASTEXITCODE
        }
        if ($exitCode -eq 0 -and $scenario.name -eq 'baseline') {
            & $java "-Djava.io.tmpdir=$run" -cp ($classes + ';' + $classpath) 'io.github.iamwilmar.mhriseport.PowerHudCalculationTest' *> (Join-Path $caseOut 'power-hud.log')
            $record.powerHudExit = $LASTEXITCODE
        }
        if ($exitCode -eq 0 -and $scenario.name -eq 'without-all') {
            & $java "-Djava.io.tmpdir=$run" -cp ($classes + ';' + $classpath) 'io.github.iamwilmar.mhriseport.RiseOptionalModulesAbsentTest' *> (Join-Path $caseOut 'bridge.log')
            $record.bridgeExit = $LASTEXITCODE
        }
        if ($exitCode -eq 0) {
            & $java "-Djava.io.tmpdir=$run" -cp ($classes + ';' + $classpath) 'io.github.iamwilmar.mhriseport.OptionalConversionModulesTest' *> (Join-Path $caseOut 'conversion-modules.log')
            $record.conversionModulesExit = $LASTEXITCODE
        }
        if ($exitCode -eq 0 -and $scenario.name -in @('without-action_bars', 'without-all')) {
            & $java "-Djava.io.tmpdir=$run" -cp ($classes + ';' + $classpath) 'io.github.iamwilmar.mhriseport.ControlsActionBarsTest' '--without-action-bars' *> (Join-Path $caseOut 'action-bars.log')
            $record.actionBarsExit = $LASTEXITCODE
        }
        if ($exitCode -eq 0 -and $sceneFallback) {
            & $java "-Djava.io.tmpdir=$run" -cp ($classes + ';' + $classpath) 'io.github.iamwilmar.mhriseport.RiseSceneLayoutSnapshotTest' *> (Join-Path $caseOut 'scene-layout.log')
            $record.sceneLayoutExit = $LASTEXITCODE
        }
        $results += [pscustomobject]$record
        Write-Output ($scenario.name + ': compile=' + $exitCode + ', sources=' + $sources.Count)
        [ordered]@{ run = $run; modules = @($directories.Name); scenarios = @($results) } |
            ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $Out 'results.json') -Encoding UTF8
    }
} finally {
    $env:TEMP = $oldTemp
    $env:TMP = $oldTmp
}
$failed = @($results | Where-Object { $_.compileExit -ne 0 -or ($_.PSObject.Properties.Name -contains 'bridgeExit' -and $_.bridgeExit -ne 0) -or ($_.PSObject.Properties.Name -contains 'hudExit' -and $_.hudExit -ne 0) -or ($_.PSObject.Properties.Name -contains 'actionBarsExit' -and $_.actionBarsExit -ne 0) -or ($_.PSObject.Properties.Name -contains 'sceneLayoutExit' -and $_.sceneLayoutExit -ne 0) -or ($_.PSObject.Properties.Name -contains 'conversionModulesExit' -and $_.conversionModulesExit -ne 0) -or ($_.PSObject.Properties.Name -contains 'powerHudExit' -and $_.powerHudExit -ne 0) })
if ($failed.Count -gt 0) { throw ('Optional module removal checks failed: ' + (($failed | ForEach-Object { $_.name }) -join ', ')) }
Write-Output ('All ' + $results.Count + ' Java removal scenarios passed. Evidence: ' + (Join-Path $Out 'results.json'))
