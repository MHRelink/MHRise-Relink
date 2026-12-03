param(
    [string]$Out = (Join-Path $env:TEMP 'rise-touch-modules'),
    [string]$Jdk = $env:JAVA_HOME,
    [string]$Sdk = $env:ANDROID_SDK_ROOT
)
$ErrorActionPreference = 'Stop'
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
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
    $classes = @('Controls', 'RiseGameState', 'RisePalamuteRide', 'RiseRadialTouch', 'RiseDshGesture', 'RiseItemPouchTouch', 'RiseAutoZr', 'RiseTouchWheel', 'RiseMenuPointerTouch', 'RiseButtonCameraSwipe', 'RiseButtonPulse',
        'RiseFloatingStick', 'RiseDpadToggle', 'RiseMapLayout', 'RiseItemBarLayout', 'RiseWirebugLayout',
        'RiseWeaponScrollLayout', 'RiseRadialLayout', 'RiseShortcutLayout', 'RiseHudEditor', 'RiseThermalBoost', 'RiseTouchOutput', 'LayoutFiles') |
        ForEach-Object { "$src/$_.java" }
    & "$Jdk/bin/javac.exe" -encoding UTF-8 -cp $jar -d "$Out/java" @classes "$PSScriptRoot/RiseDshGestureTest.java" "$PSScriptRoot/RiseTouchModulesTest.java" "$PSScriptRoot/ControlsActionBarsTest.java" "$PSScriptRoot/RisePalamuteRideTest.java" "$PSScriptRoot/RiseRadialTouchTest.java" "$PSScriptRoot/RiseHudEditorTest.java"
    Check 'Java compile'
    foreach ($test in @('RiseDshGestureTest', 'RiseTouchModulesTest', 'ControlsActionBarsTest', 'RisePalamuteRideTest', 'RiseRadialTouchTest', 'RiseHudEditorTest')) {
        & "$Jdk/bin/java.exe" -cp "$Out/java;$jar" "io.github.iamwilmar.mhriseport.$test"
        Check $test
    }
    & python "$PSScriptRoot/rise_weapon_scroll_layout_test.py"
    Check 'HUD layout and radial dispatch tests'
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" "$PSScriptRoot/back_key_policy_test.cpp" "/Fo$Out/" "/Fe$Out/back_key_policy_test.exe"
    Check 'Back key policy compile'
    & "$Out/back_key_policy_test.exe"; Check 'Back key policy test'
    $ndk = "$Sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/sysroot/usr/include"
    foreach ($folder in @('vulkan', 'vk_video')) { Copy-Item -LiteralPath "$ndk/$folder" -Destination "$Out/include" -Recurse -Force }
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" /I "$Out/include" "$PSScriptRoot/mhgu_display_test.cpp" "$root/runtime/src/nnsdk/nvn/mhgu_display.cpp" "$root/runtime/src/nnsdk/nvn/sampler_compat.cpp" "$root/runtime/src/nnsdk/nvn/depth_bias_compat.cpp" "/Fo$Out/" "/Fe$Out/mhgu_display_test.exe"
    Check 'Display test compile'
    & "$Out/mhgu_display_test.exe"; Check 'Display test'
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" "$PSScriptRoot/game_profile_test.cpp" "/Fo$Out/" "/Fe$Out/game_profile_test.exe"
    Check 'Game profile compile'
    & "$Out/game_profile_test.exe"; Check 'Game profile test'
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
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" /I $lua "$PSScriptRoot/rise_palamute_ride_test.cpp" "$root/runtime/src/loader/rise_palamute_ride.cpp" "$Out/lua-host.lib" "/Fo$Out/" "/Fe$Out/rise_palamute_ride_test.exe"
    Check 'Palamute action tests compile'
    & "$Out/rise_palamute_ride_test.exe"
    Check 'Palamute action tests'
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" /I $lua "$PSScriptRoot/rise_touch_test.cpp" "$Out/lua-host.lib" "/Fo$Out/" "/Fe$Out/rise_touch_test.exe"
    Check 'Built-in touch tests compile'
    & "$Out/rise_touch_test.exe"; Check 'Built-in touch tests'
    & cl.exe /nologo /std:c++20 /EHsc /I "$root/runtime/src" /I $lua "$PSScriptRoot/rise_menu_pointer_test.cpp" "$Out/lua-host.lib" "/Fo$Out/" "/Fe$Out/rise_menu_pointer_test.exe"
    Check 'Menu pointer tests compile'
    & "$Out/rise_menu_pointer_test.exe"; Check 'Menu pointer tests'
    Write-Output 'Touch/display/profile host tests passed. No device used.'
} finally { Pop-Location }
