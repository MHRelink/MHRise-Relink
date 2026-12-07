param(
    [string]$Out = '',
    [string]$Jdk = $env:JAVA_HOME,
    [string]$Sdk = $env:ANDROID_SDK_ROOT
)
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
if (-not $Out) { $Out = Join-Path $root 'build/test-output/rise-touch-modules' }
$Out = [IO.Path]::GetFullPath($Out)
if (-not $Jdk -or -not $Sdk) { throw 'Set JAVA_HOME and ANDROID_SDK_ROOT first.' }
$env:TEMP = $Out
$env:TMP = $Out
New-Item -ItemType Directory -Force -Path "$Out/java", "$Out/lua", "$Out/include" | Out-Null
Push-Location $Out
try {
    function Check([string]$what) { if ($LASTEXITCODE -ne 0) { throw "$what failed ($LASTEXITCODE)" } }
    $src = "$root/android/java/io/github/iamwilmar/mhriseport"
    $jar = "$Sdk/platforms/android-33/android.jar"
    $archiveJar = "$root/build/apk/mod-archive.jar"
    if (-not (Test-Path -LiteralPath $archiveJar)) {
        & python "$root/tools/mod_archive_dependency.py" $Out
        Check 'Archive dependency'
        $archiveJar = "$Out/mod-archive.jar"
    }
    $classes = @(Get-ChildItem -LiteralPath "$root/android/java" -Filter '*.java' -Recurse | ForEach-Object { $_.FullName })
    $moduleTests = @()
    if (Test-Path -LiteralPath "$root/modules") {
        $moduleJava = @(Get-ChildItem -LiteralPath "$root/modules" -Filter '*.java' -Recurse)
        $classes += @($moduleJava | Where-Object { $_.FullName -notmatch '[/\\]tests[/\\]' } | ForEach-Object { $_.FullName })
        $moduleTests = @($moduleJava | Where-Object { $_.FullName -match '[/\\]tests[/\\]' -and $_.Name -like '*Test.java' })
    }
    $tests = @('RiseDshGestureTest', 'RiseTouchModulesTest', 'ControlsActionBarsTest', 'RiseRadialTouchTest', 'RiseHudEditorTest')
    $optionalTests = [ordered]@{
        RiseWheelRetentionTest = @('wheel_retention/RiseWheelRetention.java')
        RiseMotionRumbleTest = @('gyro_motion/RiseGyroMotionModule.java', 'game_rumble/RiseGameRumbleModule.java')
    }
    foreach ($entry in $optionalTests.GetEnumerator()) {
        $available = Test-Path -LiteralPath "$PSScriptRoot/$($entry.Key).java"
        foreach ($source in $entry.Value) { $available = $available -and (Test-Path -LiteralPath "$root/modules/$source") }
        if ($available) { $tests += $entry.Key }
    }
    $testSources = @($tests | ForEach-Object { "$PSScriptRoot/$_.java" })
    $testSources += @($moduleTests | ForEach-Object { $_.FullName })
    $tests += @($moduleTests | ForEach-Object { $_.BaseName })
    & "$Jdk/bin/javac.exe" -encoding UTF-8 -cp "$jar;$archiveJar" -d "$Out/java" @classes @testSources
    Check 'Java compile'
    foreach ($test in $tests) {
        & "$Jdk/bin/java.exe" "-Djava.io.tmpdir=$Out" -cp "$Out/java;$jar;$archiveJar" "io.github.iamwilmar.mhriseport.$test"
        Check $test
    }
    if (Test-Path -LiteralPath "$root/modules/wirebug_mode/tests/touch_routing_test.py") {
        & python "$root/modules/wirebug_mode/tests/touch_routing_test.py" "$Out/java" "$jar;$archiveJar" "$Out/wirebug-routing"
        Check 'Wirebug mode touch routing tests'
    }
    & python "$PSScriptRoot/apk131_android_routing_test.py"
    Check 'Android routing tests'
    & python "$PSScriptRoot/wheel_branch_hold_test.py" "$Out/wheel-branch-hold"
    Check 'Wheel branch DOWN and hold tests'
    & python "$PSScriptRoot/rise_weapon_scroll_layout_test.py"
    Check 'HUD layout and radial dispatch tests'
    & python "$PSScriptRoot/hud_edit_viewport_test.py"
    Check 'HUD game viewport tests'
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" "$PSScriptRoot/back_key_policy_test.cpp" "/Fo$Out/" "/Fe$Out/back_key_policy_test.exe"
    Check 'Back key policy compile'
    & "$Out/back_key_policy_test.exe"; Check 'Back key policy test'
    $ndk = "$Sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/sysroot/usr/include"
    foreach ($folder in @('vulkan', 'vk_video')) { Copy-Item -LiteralPath "$ndk/$folder" -Destination "$Out/include" -Recurse -Force }
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" /I "$Out/include" "$PSScriptRoot/mhgu_display_test.cpp" "$root/runtime/src/nnsdk/nvn/mhgu_display.cpp" "$root/runtime/src/nnsdk/nvn/sampler_compat.cpp" "$root/runtime/src/nnsdk/nvn/depth_bias_compat.cpp" "/Fo$Out/" "/Fe$Out/mhgu_display_test.exe"
    Check 'Display test compile'
    & "$Out/mhgu_display_test.exe"; Check 'Display test'
    & python "$PSScriptRoot/executor_sync_routing_test.py"
    Check 'Executor synchronization routing tests'
    & python "$PSScriptRoot/tessellation_mode_test.py" "$Out/tessellation"
    Check 'Tessellation mode tests'
    & python "$PSScriptRoot/mixed_vertex_stream_test.py" "$Out/mixed-vertex"
    Check 'Mixed vertex stream tests'
    & python "$PSScriptRoot/mixed_index_stream_test.py" "$Out/mixed-index"
    Check 'Mixed index stream tests'
    & cl.exe /nologo /utf-8 /std:c++20 /EHsc /I "$root/runtime/src" /I "$root/runtime/recompiler" /I "$root/runtime/external/volk" /I "$Out/include" "$PSScriptRoot/dispatch_sync_test.cpp" "/Fo$Out/" "/Fe$Out/dispatch_sync_test.exe"
    Check 'Dispatch synchronization compile'
    & "$Out/dispatch_sync_test.exe"; Check 'Dispatch synchronization test'
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" "$PSScriptRoot/game_profile_test.cpp" "/Fo$Out/" "/Fe$Out/game_profile_test.exe"
    Check 'Game profile compile'
    & "$Out/game_profile_test.exe"; Check 'Game profile test'
    foreach ($test in @('optional_graphics_test', 'optional_overlay_test')) {
        if (-not (Test-Path -LiteralPath "$PSScriptRoot/$test.cpp")) { continue }
        & cl.exe /nologo /std:c++20 /EHsc /I "$root/modules" "$PSScriptRoot/$test.cpp" "/Fo$Out/" "/Fe$Out/$test.exe"
        Check "$test compile"
        & "$Out/$test.exe" "$Out/$test"
        Check $test
    }
    if ((Test-Path -LiteralPath "$root/modules/gyro_motion/motion.cpp") -and
            (Test-Path -LiteralPath "$root/modules/game_rumble/game_rumble.cpp")) {
        & cl.exe /nologo /std:c++20 /EHsc /I "$root/modules" "$PSScriptRoot/optional_motion_rumble_test.cpp" "$root/modules/gyro_motion/motion.cpp" "$root/modules/game_rumble/game_rumble.cpp" "/Fo$Out/" "/Fe$Out/optional_motion_rumble_test.exe"
        Check 'Optional motion and game rumble compile'
        & "$Out/optional_motion_rumble_test.exe"
        Check 'Optional motion and game rumble test'
    }
    $lua = "$root/build/android-release-Ninja/_deps/lua54-src/src"
    if (-not (Test-Path -LiteralPath $lua)) { $lua = "$root/build/android-release/_deps/lua54-src/src" }
    $sources = Get-ChildItem -LiteralPath $lua -Filter '*.c' | Where-Object { $_.Name -notin @('lua.c', 'luac.c') } | ForEach-Object { $_.FullName }
    if ($sources.Count -lt 20) { throw 'Configure the Android Lua build before running these tests.' }
    & cl.exe /nologo /O2 /c /TC /D_CRT_SECURE_NO_WARNINGS /I $lua @sources "/Fo$Out/lua/" *> "$Out/lua-build.log"
    Check 'Host Lua compile'
    $objects = Get-ChildItem "$Out/lua/*.obj" | ForEach-Object { $_.FullName }
    & lib.exe /nologo "/OUT:$Out/lua-host.lib" @objects
    Check 'Host Lua library'
    & cl.exe /nologo /O2 /D_CRT_SECURE_NO_WARNINGS /I $lua "$lua/lua.c" "$Out/lua-host.lib" "/Fo$Out/" "/Fe$Out/lua.exe"
    Check 'Host Lua interpreter'
    & "$Out/lua.exe" "$PSScriptRoot/rise_radial_touch_test.lua" "$root/runtime/src/loader/rise_radial_touch.lua.h"
    Check 'Radial geometry tests'
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" /I $lua "$PSScriptRoot/lua_values_test.cpp" "$root/runtime/src/loader/lua_values.cpp" "$Out/lua-host.lib" "/Fo$Out/" "/Fe$Out/lua_values_test.exe"
    Check 'Lua value bindings compile'
    & "$Out/lua_values_test.exe"
    Check 'Lua value bindings test'
    & python "$PSScriptRoot/lua_events_test.py" "$Out/lua-events" "$Out/lua-host.lib"
    Check 'Lua deferred config save and event tests'
    & python "$PSScriptRoot/boxed_primitive_arguments_test.py" "$Out/boxed-primitives" "$Out/lua-host.lib"
    Check 'Boxed numeric argument conversion tests'
    if (Test-Path -LiteralPath "$root/modules/auto_run/tests/run_mode_test.lua") {
        & "$Out/lua.exe" "$root/modules/auto_run/tests/run_mode_test.lua" "$root/modules/auto_run/run_mode.lua.h"
        Check 'Game operation mode run key tests'
    }
    if (Test-Path -LiteralPath "$root/modules/bow_stick_x/tests/bow_state_test.lua") {
        & "$Out/lua.exe" "$root/modules/bow_stick_x/tests/bow_state_test.lua" "$root/modules/bow_stick_x/bow_state.lua.h"
        Check 'Bow weapon recognition tests'
    }
    if (Test-Path -LiteralPath "$root/modules/wirebug_mode/tests/wirebug_mode_test.lua") {
        & "$Out/lua.exe" "$root/modules/wirebug_mode/tests/wirebug_mode_test.lua" "$root/runtime/src/loader/rise_wirebug_mode.lua.h"
        Check 'Wirebug operation mode tests'
    }
    if (Test-Path -LiteralPath "$root/modules/ammo_hud_layout/tests/ammo_layout_test.lua") {
        & "$Out/lua.exe" "$root/modules/ammo_hud_layout/tests/ammo_layout_test.lua" "$root/modules/ammo_hud_layout/ammo_layout.lua.h" "$root/runtime/src/loader/rise_hud_transform.lua.h"
        Check 'Ammo HUD outer and inner layout tests'
    }
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" /I $lua "$PSScriptRoot/rise_touch_test.cpp" "$Out/lua-host.lib" "/Fo$Out/" "/Fe$Out/rise_touch_test.exe"
    Check 'Built-in touch tests compile'
    & "$Out/rise_touch_test.exe"; Check 'Built-in touch tests'
    & python "$PSScriptRoot/hud_map_follow_test.py" "$Out/hud-map-follow" "$Out/lua-host.lib"
    Check 'HUD map follow scheduler tests'
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" /I $lua "$PSScriptRoot/rise_menu_pointer_test.cpp" "$Out/lua-host.lib" "/Fo$Out/" "/Fe$Out/rise_menu_pointer_test.exe"
    Check 'Menu pointer tests compile'
    & "$Out/rise_menu_pointer_test.exe"; Check 'Menu pointer tests'
    Write-Output 'Touch/display/profile host tests passed. No device used.'
} finally { Pop-Location }
