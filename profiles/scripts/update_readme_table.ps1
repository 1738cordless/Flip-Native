# Regenerates the Supported Games Table in README.md from profiles/games.tsv
param(
    [string]$RepoRoot = "d:\AI VIBE APP BUILDS\Flip Native"
)

$ErrorActionPreference = "Stop"
$tsvPath = Join-Path $RepoRoot "profiles\games.tsv"
$readmePath = Join-Path $RepoRoot "README.md"
$version = (Get-Content (Join-Path $RepoRoot "profiles\VERSION") -Raw).Trim()

$rows = Import-Csv -Path $tsvPath -Delimiter "`t"
$sb = New-Object System.Text.StringBuilder
[void]$sb.AppendLine("<!-- FLIPNATIVE begin: Supported games table generated from profiles/games.tsv -->")
[void]$sb.AppendLine("")
[void]$sb.AppendLine("Flip Native **$version** ships with **$($rows.Count) tuned per-game & shader profiles** ready for Direct Play or Native Build compilation.")
[void]$sb.AppendLine("")
[void]$sb.AppendLine("| Game | Game Code | System | Shader Profile | Default Layout | Battery Profile | Status |")
[void]$sb.AppendLine("|---|---|---|---|---|---|---|")
foreach ($r in $rows) {
    $sysBadge = if ($r.system -eq "DSi-Enhanced") { "DSi-Enhanced" } else { "DS" }
    [void]$sb.AppendLine("| $($r.clean_title) | ``$($r.game_code)`` | $sysBadge | ``$($r.shader_profile)`` | ``$($r.layout)`` | ``$($r.battery_mode)`` | $($r.status) |")
}
[void]$sb.AppendLine("")
[void]$sb.Append("<!-- FLIPNATIVE end -->")

$tableBlock = $sb.ToString()
$readme = Get-Content $readmePath -Raw -Encoding UTF8
$pattern = '(?s)<!-- FLIPNATIVE begin:.*?<!-- FLIPNATIVE end -->'
$updated = [regex]::Replace($readme, $pattern, $tableBlock)
Set-Content -Path $readmePath -Value $updated -Encoding UTF8
Write-Host "Updated Supported Games table in README.md ($($rows.Count) games)"
