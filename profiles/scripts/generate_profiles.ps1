# Flip Native — Per-Game & Shader Profile Generator
# Scans a directory of .nds ROMs, reads actual Nintendo DS/DSi binary headers,
# strips all (...) and [...] region/revision tags for clean display & build folder names,
# and generates profiles/games.json, profiles/games.tsv, and android/app/src/main/assets/profiles/games.json.

param(
    [string]$RomDir = "D:\AI VIBE APP BUILDS\Vibe Apps\Frontend TEST",
    [string]$RepoRoot = "d:\AI VIBE APP BUILDS\Flip Native",
    [string]$Version = "0.1.0-alpha"
)

$ErrorActionPreference = "Stop"

function Get-CleanTitle([string]$fileName) {
    $name = [System.IO.Path]::GetFileNameWithoutExtension($fileName)
    # Strip all (...) and [...] tags like (USA), (Rev 1), (En,Fr,Es), (NDSi Enhanced)
    $name = [regex]::Replace($name, '\s*\([^)]*\)', '')
    $name = [regex]::Replace($name, '\s*\[[^\]]*\]', '')
    $name = [regex]::Replace($name, '\s{2,}', ' ').Trim()
    if ($name -match '^(.+),\s*The$') {
        $name = "The " + $Matches[1]
    }
    return $name
}

function Get-GameTuning([string]$cleanName, [string]$gameCode, [string]$system) {
    # Curated performance, shader, JIT, battery, and layout tuning per game archetype
    # Categories: 3D-Heavy, 2D-Pixel, Touch-Action, RPG-Hybrid, Rhythm-Touch, Strategy-Dual
    $is3DHeavy = $cleanName -match 'Mario Kart|Metroid Prime|Final Fantasy III|Final Fantasy IV|Mario Hoops|Ninja Gaiden|Mario & Sonic|Marvel Super Hero|Nicktoons|Animal Crossing|Pokemon - Black|Pokemon - White|Pokemon - Diamond|Pokemon - Pearl|Pokemon - Platinum|Pokemon - HeartGold|Pokemon - SoulSilver|New Super Mario|Mario Party'
    $isTouchPrimary = $cleanName -match 'Elite Beat Agents|Ninja Gaiden|Pokemon Ranger|Pokemon Dash|Pokemon Trozei|Mario vs\. Donkey Kong|Plants vs\. Zombies|The World Ends with You'
    $is2DPixel = $cleanName -match 'Advance Wars|Chrono Trigger|Final Fantasy Tactics|Mario & Luigi|Mega Man Zero|Metal Slug|Pokemon Mystery Dungeon|Pokemon Conquest|Adventure Time|Nine Hours'

    $shaderProfile = if ($is3DHeavy) { "hd_3d_clean" } elseif ($is2DPixel) { "native_sharp" } else { "lcd_grid" }
    $resolutionScale = if ($is3DHeavy) { 2 } else { 1 }
    $jitMaxBlockSize = if ($cleanName -match 'Metroid Prime|Mario Kart|Pokemon - Black|Pokemon - White|Ninja Gaiden') { 32 } elseif ($is3DHeavy) { 24 } else { 32 }
    $jitFastMemory = $true
    $jitBranchOpt = $true
    $jitLiteralOpt = $true
    $threaded3D = $is3DHeavy
    $batteryMode = if ($cleanName -match 'Metroid Prime|Mario Kart|Ninja Gaiden|Mario & Sonic|Pokemon - Black Version 2|Pokemon - White Version 2') { "balanced_perf" } else { "battery_smart" }
    $defaultLayout = if ($cleanName -match 'Ninja Gaiden') { "book_vertical" }
                     elseif ($cleanName -match 'Elite Beat Agents|Pokemon Ranger|Mario vs\. Donkey Kong|Pokemon Trozei|Plants vs\. Zombies') { "hybrid_bottom" }
                     elseif ($cleanName -match 'Metroid Prime|Mario Kart|New Super Mario|Mega Man Zero|Metal Slug|Mario & Luigi') { "hybrid_top" }
                     else { "stacked" }
    $dsiModeDefault = ($system -eq "DSi-Enhanced")
    $notes = if ($dsiModeDefault) {
        "DSi-Enhanced title: runs in DS mode out of the box; optional DSi mode unlocks 134 MHz clock & extra RAM."
    } elseif ($isTouchPrimary) {
        "Touch-focused profile: hybrid bottom screen emphasis with low-latency stylus polling."
    } elseif ($is3DHeavy) {
        "3D hardware profile: 2x native resolution, threaded 3D rasterizer, pre-warmed HD Clean shader."
    } else {
        "2D pixel-perfect profile: integer-sharp scaling with smart idle-sleep battery optimization."
    }

    return @{
        shaderProfile    = $shaderProfile
        resolutionScale  = $resolutionScale
        jitEnabled       = $true
        jitMaxBlockSize  = $jitMaxBlockSize
        jitBranchOpt     = $jitBranchOpt
        jitLiteralOpt    = $jitLiteralOpt
        jitFastMemory    = $jitFastMemory
        threaded3D       = $threaded3D
        frameLimitFps    = 60
        batteryMode      = $batteryMode
        defaultLayout    = $defaultLayout
        audioInterp      = "cosine"
        dsiEnhanced      = $dsiModeDefault
        notes            = $notes
    }
}

$files = Get-ChildItem -Path $RomDir -Filter "*.nds" | Sort-Object Name
$profiles = @()

foreach ($f in $files) {
    $fs = [System.IO.File]::OpenRead($f.FullName)
    $hdr = New-Object byte[] 512
    [void]$fs.Read($hdr, 0, 512)
    $fs.Close()

    $rawTitle  = ([System.Text.Encoding]::ASCII.GetString($hdr, 0, 12)).Trim([char]0, ' ')
    $gameCode  = ([System.Text.Encoding]::ASCII.GetString($hdr, 12, 4)).Trim([char]0)
    $makerCode = ([System.Text.Encoding]::ASCII.GetString($hdr, 16, 2)).Trim([char]0)
    $unitCode  = $hdr[0x12]
    $romVer    = $hdr[0x1E]
    $arm9Off   = [BitConverter]::ToUInt32($hdr, 0x20)
    $arm9Entry = [BitConverter]::ToUInt32($hdr, 0x24)
    $arm9Ram   = [BitConverter]::ToUInt32($hdr, 0x28)
    $arm9Size  = [BitConverter]::ToUInt32($hdr, 0x2C)
    $arm7Off   = [BitConverter]::ToUInt32($hdr, 0x30)
    $arm7Size  = [BitConverter]::ToUInt32($hdr, 0x3C)
    $bannerOff = [BitConverter]::ToUInt32($hdr, 0x68)
    $hdrCrc    = [BitConverter]::ToUInt16($hdr, 0x15E)

    $cleanName = Get-CleanTitle $f.Name
    $system = switch ($unitCode) {
        0 { "NDS" }
        2 { "DSi-Enhanced" }
        3 { "DSi-Exclusive" }
        default { "NDS" }
    }
    $tuning = Get-GameTuning -cleanName $cleanName -gameCode $gameCode -system $system

    # Build folder name is ALWAYS the clean game name (filesystem-safe), NEVER numeric IDs
    $buildFolderName = [regex]::Replace($cleanName, '[<>:"/\\|?*]', '')

    $profiles += [ordered]@{
        gameCode        = $gameCode
        cleanTitle      = $cleanName
        buildFolderName = $buildFolderName
        headerTitle     = $rawTitle
        makerCode       = $makerCode
        system          = $system
        romVersion      = $romVer
        headerCrc16     = ('{0:X4}' -f $hdrCrc)
        sizeBytes       = $f.Length
        arm9            = [ordered]@{
            romOffset   = ('0x{0:X8}' -f $arm9Off)
            entryAddr   = ('0x{0:X8}' -f $arm9Entry)
            ramAddr     = ('0x{0:X8}' -f $arm9Ram)
            sizeBytes   = $arm9Size
        }
        arm7            = [ordered]@{
            romOffset   = ('0x{0:X8}' -f $arm7Off)
            sizeBytes   = $arm7Size
        }
        bannerOffset    = ('0x{0:X8}' -f $bannerOff)
        profile         = $tuning
        status          = "Profiled"
    }
}

$profilesDir = Join-Path $RepoRoot "profiles"
$assetsProfilesDir = Join-Path $RepoRoot "android\app\src\main\assets\profiles"
New-Item -ItemType Directory -Force -Path $profilesDir | Out-Null
New-Item -ItemType Directory -Force -Path $assetsProfilesDir | Out-Null

# Write VERSION
Set-Content -Path (Join-Path $profilesDir "VERSION") -Value $Version -NoNewline

# Write games.json
$catalog = [ordered]@{
    schemaVersion = 1
    appVersion    = $Version
    generatedAt   = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
    totalGames    = $profiles.Count
    games         = $profiles
}
$json = $catalog | ConvertTo-Json -Depth 6
Set-Content -Path (Join-Path $profilesDir "games.json") -Value $json -Encoding UTF8
Set-Content -Path (Join-Path $assetsProfilesDir "games.json") -Value $json -Encoding UTF8

# Write games.tsv (Peanuts-Native style)
$tsvLines = @("clean_title`tgame_code`tsystem`tshader_profile`tresolution`tlayout`tbattery_mode`tstatus")
foreach ($p in $profiles) {
    $tsvLines += "$($p.cleanTitle)`t$($p.gameCode)`t$($p.system)`t$($p.profile.shaderProfile)`t$($p.profile.resolutionScale)x`t$($p.profile.defaultLayout)`t$($p.profile.batteryMode)`t$($p.status)"
}
Set-Content -Path (Join-Path $profilesDir "games.tsv") -Value ($tsvLines -join "`n") -Encoding UTF8

Write-Host "Generated profiles for $($profiles.Count) games -> $profilesDir\games.json and $assetsProfilesDir\games.json"
