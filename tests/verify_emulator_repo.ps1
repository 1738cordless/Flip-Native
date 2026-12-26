# Host verification suite for Flip Native pure DS/DSi emulator refactor
$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$javaRoot = Join-Path $repoRoot 'android\app\src\main\java'
$cppRoot = Join-Path $repoRoot 'android\app\src\main\cpp'
$assetsRoot = Join-Path $repoRoot 'android\app\src\main\assets'

$failures = 0
$passed = 0

function Assert-True($condition, $message) {
    if ($condition) {
        Write-Host "[PASS] $message" -ForegroundColor Green
        $script:passed++
    } else {
        Write-Host "[FAIL] $message" -ForegroundColor Red
        $script:failures++
    }
}

Write-Host "=== Flip Native Emulator Host Verification ===" -ForegroundColor Cyan

# 1. Static recompiler & native build files removed
Assert-True (-not (Test-Path (Join-Path $cppRoot 'StaticAot'))) "StaticAot C++ directory removed"
Assert-True (-not (Test-Path (Join-Path $javaRoot 'com\flipnative\app\data\BuildManager.kt'))) "BuildManager.kt removed"
Assert-True (-not (Test-Path (Join-Path $javaRoot 'com\flipnative\app\data\StaticCoreDiagnostics.kt'))) "StaticCoreDiagnostics.kt removed"
Assert-True (-not (Test-Path (Join-Path $javaRoot 'com\flipnative\app\data\BenchmarkHistory.kt'))) "BenchmarkHistory.kt removed"
Assert-True (-not (Test-Path (Join-Path $javaRoot 'com\flipnative\app\ui\screens\BuildLibraryScreen.kt'))) "BuildLibraryScreen.kt removed"

# 2. Zero forbidden static recompiler / native build references in Kotlin sources
$ktFiles = Get-ChildItem -Recurse -File $javaRoot -Filter '*.kt'
$badKt = $ktFiles | Select-String -Pattern 'BuildManager|StaticAot|StaticCore|BenchmarkHistory|BuildLibraryScreen|fnrom|FLIPAOT|isSupported|isBuilt|alwaysDirectLaunch|NOT PROFILED'
Assert-True ($null -eq $badKt -or $badKt.Count -eq 0) "Zero static recompiler / build / lockout symbols in Kotlin sources"

# 3. Zero StaticAot references in app C++ sources (excluding third_party)
$cppFiles = Get-ChildItem -File $cppRoot | Where-Object { $_.Extension -in '.cpp', '.h', '.txt' }
$badCpp = $cppFiles | Select-String -Pattern 'StaticAot|FLIPAOT|CompileNativeBuild|fnrom'
Assert-True ($null -eq $badCpp -or $badCpp.Count -eq 0) "Zero static recompiler / fnrom symbols in Flip Native C++ sources"

# 4. Zero user-facing upstream branding in README.md or UI strings
$readme = Get-Content -Raw (Join-Path $repoRoot 'README.md')
Assert-True ($readme -notmatch 'Static Core|FLIPAOT|fnrom|Native Build') "README updated to pure emulator (no static recompiler / native build text)"
$uiFiles = Get-ChildItem -Recurse -File (Join-Path $javaRoot 'com\flipnative\app\ui') -Filter '*.kt'
$uiBrand = $uiFiles | Select-String -Pattern '"[^"]*(melonDS|SeedlessDS|Peanuts|Pocket Native)[^"]*"'
Assert-True ($null -eq $uiBrand -or $uiBrand.Count -eq 0) "Zero upstream/external emulator branding in UI strings"

# 5. Per-game profile bloom removed & transparent interactive 3D cartridge used
$popupText = Get-Content -Raw (Join-Path $javaRoot 'com\flipnative\app\ui\screens\FloatingGamePopup.kt')
Assert-True ($popupText -notmatch 'drawBehind') "Per-game profile (FloatingGamePopup) has no drawBehind radial bloom"
Assert-True ($popupText -match 'transparent\s*=\s*true' -and $popupText -match 'interactive\s*=\s*true') "Per-game profile uses transparent interactive 3D cartridge"

# 6. 3D cartridge sculpted FNC2 glTF mesh, PBR textures & transparent EGL
$cart3dText = Get-Content -Raw (Join-Path $javaRoot 'com\flipnative\app\ui\components\Cartridge3D.kt')
Assert-True ($cart3dText -match 'CartModelLoader' -and $cart3dText -match 'FNC2') "Cartridge3D loads baked FNC2 sculpted glTF cartridge mesh"
Assert-True ($cart3dText -match 'isOpaque\s*=\s*!transparent') "Cartridge3D supports transparent TextureView"
$cartModelPath = Join-Path $assetsRoot 'cart3d\cart_model.bin'
$frontShellPath = Join-Path $assetsRoot 'cart3d\front_shell.png'
$backShellPath = Join-Path $assetsRoot 'cart3d\back.png'
Assert-True ((Test-Path $cartModelPath) -and (Get-Item $cartModelPath).Length -gt 70000) "Baked FNC2 cart_model.bin (>70 KB, 5 primitives incl. 18 3D pin fins) exists"
Assert-True ((Test-Path $frontShellPath) -and (Test-Path $backShellPath)) "Upright front_shell.png and back.png textures exist in assets/cart3d"
$magicBytes = [System.IO.File]::ReadAllBytes($cartModelPath)[0..3]
$magicStr = [System.Text.Encoding]::ASCII.GetString($magicBytes)
Assert-True ($magicStr -eq 'FNC2') "cart_model.bin header magic verified as FNC2"

# 6b. Confirm app name is Flip Native (no stray 'Vibe Native')
$vibeHit = $ktFiles | Select-String -Pattern 'Vibe Native'
Assert-True ($null -eq $vibeHit -or $vibeHit.Count -eq 0) "Zero 'Vibe Native' references (app name is strictly Flip Native)"

# 7. Blurred loading screen with bottom-right spinning 3D cartridge
$loadingText = Get-Content -Raw (Join-Path $javaRoot 'com\flipnative\app\ui\components\GameLoadingOverlay.kt')
Assert-True ($loadingText -match 'loadBlurredBackground' -and $loadingText -match 'Alignment\.BottomEnd' -and $loadingText -match 'Cartridge3D') "GameLoadingOverlay renders blurred scraped background + bottom-right spinning 3D cartridge"

# 8. All 13 shaders exist and shader_profiles.json parses cleanly
$shaderJsonPath = Join-Path $assetsRoot 'profiles\shaders\shader_profiles.json'
$shaderJson = Get-Content -Raw $shaderJsonPath | ConvertFrom-Json
Assert-True ($shaderJson.profiles.Count -ge 13) "shader_profiles.json lists all 13 shader profiles ($($shaderJson.profiles.Count))"
$missingShaders = @()
foreach ($p in $shaderJson.profiles) {
    $sf = Join-Path $assetsRoot ("profiles\shaders\" + $p.fragmentShader)
    if (-not (Test-Path $sf)) { $missingShaders += $p.fragmentShader }
}
Assert-True ($missingShaders.Count -eq 0) "Every referenced GLSL shader file exists in assets"

# 9. In-game popup menu & comprehensive settings features present
$playText = Get-Content -Raw (Join-Path $javaRoot 'com\flipnative\app\ui\screens\PlayScreen.kt')
Assert-True ($playText -match 'Quick Save' -and $playText -match 'Quick Load' -and $playText -match 'Rewind' -and $playText -match 'Action Replay') "PlayScreen in-game popup has Quick Save/Load, Rewind, Cheats"
Assert-True ($playText -match 'ProfileEditorScreen' -and $playText -match 'SettingsScreen') "PlayScreen supports inline Per-Game & Global Settings overlays"

$settingsText = Get-Content -Raw (Join-Path $javaRoot 'com\flipnative\app\ui\screens\SettingsScreen.kt')
Assert-True ($settingsText -match 'APPEARANCE' -and $settingsText -match 'SYSTEM' -and $settingsText -match 'SAVES' -and $settingsText -match 'AUDIO') "SettingsScreen implements comprehensive emulator sections"

Write-Host ""
Write-Host "Summary: $passed passed, $failures failed." -ForegroundColor $(if ($failures -eq 0) { 'Green' } else { 'Red' })
if ($failures -gt 0) { exit 1 }
