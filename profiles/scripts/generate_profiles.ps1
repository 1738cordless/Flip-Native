# Flip Native — Per-Game Metadata & Shader Profile Generator
param(
    [string]$RomDir = "D:\AI VIBE APP BUILDS\Vibe Apps\Frontend TEST",
    [string]$RepoRoot = "d:\AI VIBE APP BUILDS\Flip Native",
    [string]$Version = "0.1.4-alpha"
)

$ErrorActionPreference = "Stop"

function Get-CleanTitle([string]$fileName) {
    $name = [System.IO.Path]::GetFileNameWithoutExtension($fileName)
    $name = [regex]::Replace($name, '\s*\([^)]*\)', '')
    $name = [regex]::Replace($name, '\s*\[[^\]]*\]', '')
    $name = [regex]::Replace($name, '\s{2,}', ' ').Trim()
    if ($name -match '^(.+),\s*The$') {
        $name = "The " + $Matches[1]
    }
    return $name
}

function Get-Publisher([string]$makerCode, [string]$cleanName) {
    if ($cleanName -match 'Pokemon|Mario|Advance Wars|Animal Crossing|Metroid|Elite Beat') { return "Nintendo" }
    if ($cleanName -match 'Chrono Trigger|Final Fantasy|World Ends with You') { return "Square Enix" }
    if ($cleanName -match 'Mega Man') { return "Capcom" }
    if ($cleanName -match 'Metal Slug') { return "SNK Playmore" }
    if ($cleanName -match 'Ninja Gaiden') { return "Tecmo" }
    if ($cleanName -match 'Nine Hours') { return "Spike Chunsoft" }
    if ($cleanName -match 'Plants vs') { return "PopCap Games" }
    if ($cleanName -match 'Nicktoons|Marvel') { return "THQ" }
    if ($cleanName -match 'Adventure Time') { return "D3 Publisher" }
    switch ($makerCode) {
        "01" { return "Nintendo" }
        "08" { return "Capcom" }
        "GD" { return "Square Enix" }
        "8P" { return "Sega" }
        "78" { return "THQ" }
        "5D" { return "D3 Publisher" }
        default { return "Nintendo DS" }
    }
}

function Get-Metadata([string]$cleanName) {
    $genre = switch -Regex ($cleanName) {
        'Advance Wars|Final Fantasy Tactics|Pokemon Conquest' { "Tactical RPG" }
        'Mario Kart|Pokemon Dash' { "Racing" }
        'Chrono Trigger|Final Fantasy III|Final Fantasy IV|World Ends|Mario & Luigi' { "Action RPG" }
        'Pokemon - |Pokemon Mystery Dungeon|Pokemon Ranger' { "Monster RPG" }
        'Pokemon Trozei|Mario vs\. Donkey Kong|Plants vs' { "Puzzle Strategy" }
        'Elite Beat' { "Rhythm" }
        'New Super Mario|Mega Man|Metal Slug|Adventure Time' { "Action Platformer" }
        'Metroid Prime' { "First-Person Action" }
        'Ninja Gaiden' { "Action Adventure" }
        'Mario Hoops|Mario & Sonic' { "Sports" }
        'Mario Party' { "Party" }
        'Animal Crossing' { "Life Simulation" }
        'Nine Hours' { "Visual Novel" }
        default { "Action" }
    }
    $year = switch -Regex ($cleanName) {
        'Mario Kart|Animal Crossing|Pokemon Dash|Pokemon Trozei|Advance Wars - Dual|Mario & Luigi - Partners|Nicktoons Unite' { 2005 }
        'New Super Mario|Metroid Prime|Final Fantasy III|Elite Beat|Mario Hoops|Mario vs\. Donkey Kong 2|Pokemon Mystery Dungeon - Blue|Pokemon Ranger$' { 2006 }
        'Pokemon - Diamond|Pokemon - Pearl|Mario Party|Nicktoons - Attack' { 2007 }
        'Chrono Trigger|Final Fantasy IV|Final Fantasy Tactics|Advance Wars - Days|Metal Slug|Ninja Gaiden|World Ends|Pokemon Mystery Dungeon - Explorers of [DT]|Pokemon Ranger - Shadows' { 2008 }
        'Pokemon - Platinum|Mario & Luigi - Bowser|Mario & Sonic|Nine Hours|Pokemon Mystery Dungeon - Explorers of Sky|Marvel Super Hero' { 2009 }
        'Pokemon - HeartGold|Pokemon - SoulSilver|Mega Man Zero|Mario vs\. Donkey Kong - Mini|Pokemon Ranger - Guardian' { 2010 }
        'Pokemon - White Version$|Plants vs' { 2011 }
        'Pokemon - Black Version 2|Pokemon - White Version 2|Pokemon Conquest|Adventure Time' { 2012 }
        default { 2008 }
    }
    return @{ genre = $genre; year = $year }
}

function Get-GameTuning([string]$cleanName, [string]$gameCode, [string]$system) {
    $is3DHeavy = $cleanName -match 'Mario Kart|Metroid Prime|Final Fantasy III|Final Fantasy IV|Mario Hoops|Ninja Gaiden|Mario & Sonic|Marvel Super Hero|Nicktoons|Animal Crossing|Pokemon - Black|Pokemon - White|Pokemon - Diamond|Pokemon - Pearl|Pokemon - Platinum|Pokemon - HeartGold|Pokemon - SoulSilver|New Super Mario|Mario Party'
    $is2DPixel = $cleanName -match 'Advance Wars|Chrono Trigger|Final Fantasy Tactics|Mario & Luigi|Mega Man Zero|Metal Slug|Pokemon Mystery Dungeon|Pokemon Conquest|Adventure Time|Nine Hours'

    $shaderProfile = if ($is3DHeavy) { "hd_3d_clean" } elseif ($is2DPixel) { "native_sharp" } else { "oled_crisp" }
    $resolutionScale = if ($is3DHeavy) { 2 } else { 1 }
    $jitMaxBlockSize = if ($cleanName -match 'Metroid Prime|Mario Kart|Pokemon - Black|Pokemon - White|Ninja Gaiden') { 32 } elseif ($is3DHeavy) { 24 } else { 32 }
    $batteryMode = if ($cleanName -match 'Metroid Prime|Mario Kart|Ninja Gaiden|Mario & Sonic|Pokemon - Black Version 2|Pokemon - White Version 2') { "balanced_perf" } else { "battery_smart" }
    $defaultLayout = if ($cleanName -match 'Ninja Gaiden') { "book_vertical" }
                     elseif ($cleanName -match 'Elite Beat Agents|Pokemon Ranger|Mario vs\. Donkey Kong|Pokemon Trozei|Plants vs\. Zombies') { "hybrid_bottom" }
                     elseif ($cleanName -match 'Metroid Prime|Mario Kart|New Super Mario|Mega Man Zero|Metal Slug|Mario & Luigi') { "hybrid_top" }
                     else { "stacked" }
    $dsiModeDefault = ($system -eq "DSi-Enhanced")

    return [ordered]@{
        shadersEnabled   = $true
        shaderProfile    = $shaderProfile
        resolutionScale  = $resolutionScale
        jitEnabled       = $true
        jitMaxBlockSize  = $jitMaxBlockSize
        jitBranchOpt     = $true
        jitLiteralOpt    = $true
        jitFastMemory    = $true
        threaded3D       = $is3DHeavy
        frameLimitFps    = 60
        batteryMode      = $batteryMode
        defaultLayout    = $defaultLayout
        audioInterp      = "linear"
        dsiEnhanced      = $dsiModeDefault
        notes            = if ($dsiModeDefault) { "DSi-Enhanced profile: zero-stutter ARM64 JIT with optional DSi mode." } elseif ($is3DHeavy) { "3D tuned profile: threaded 3D rasterizer & clean shader pipeline." } else { "2D pixel-perfect profile: ultra-low GPU draw & smart battery pacing." }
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
    $system = switch ($unitCode) { 0 { "NDS" } 2 { "DSi-Enhanced" } 3 { "DSi-Exclusive" } default { "NDS" } }
    $tuning = Get-GameTuning -cleanName $cleanName -gameCode $gameCode -system $system
    $meta = Get-Metadata -cleanName $cleanName
    $pub = Get-Publisher -makerCode $makerCode -cleanName $cleanName
    $buildFolderName = [regex]::Replace($cleanName, '[<>:"/\\|?*]', '')

    $profiles += [ordered]@{
        gameCode        = $gameCode
        cleanTitle      = $cleanName
        buildFolderName = $buildFolderName
        headerTitle     = $rawTitle
        makerCode       = $makerCode
        publisher       = $pub
        genre           = $meta.genre
        releaseYear     = $meta.year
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

Set-Content -Path (Join-Path $profilesDir "VERSION") -Value $Version -NoNewline

$catalog = [ordered]@{
    schemaVersion = 2
    appVersion    = $Version
    generatedAt   = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
    totalGames    = $profiles.Count
    games         = $profiles
}
$json = $catalog | ConvertTo-Json -Depth 6
Set-Content -Path (Join-Path $profilesDir "games.json") -Value $json -Encoding UTF8
Set-Content -Path (Join-Path $assetsProfilesDir "games.json") -Value $json -Encoding UTF8

$tsvLines = @("clean_title`tgame_code`tsystem`tgenre`tpublisher`tyear`tshader_profile`tresolution`tlayout`tbattery_mode`tstatus")
foreach ($p in $profiles) {
    $tsvLines += "$($p.cleanTitle)`t$($p.gameCode)`t$($p.system)`t$($p.genre)`t$($p.publisher)`t$($p.releaseYear)`t$($p.profile.shaderProfile)`t$($p.profile.resolutionScale)x`t$($p.profile.defaultLayout)`t$($p.profile.batteryMode)`t$($p.status)"
}
Set-Content -Path (Join-Path $profilesDir "games.tsv") -Value ($tsvLines -join "`n") -Encoding UTF8
Write-Host "Generated enriched metadata & profiles for $($profiles.Count) games"
