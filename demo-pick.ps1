# demo-pick.ps1 - pick 20 iconic games per platform for FK promo video
param(
    [Parameter(Mandatory=$true)][string]$Root,
    [Parameter(Mandatory=$true)][string]$Dest
)

$sets = @(
    @{ Tag='FC';  DirMatch='FC*';  Keys=@(
        'Super Mario Bros. 3 (USA)', 'Contra (USA)', 'Mega Man 2 (USA)',
        'The Legend of Zelda (USA)', 'Metroid (USA)', 'Castlevania (USA)',
        "Kirby's Adventure (USA)", 'Punch-Out!! (USA)', 'Ninja Gaiden (USA)',
        'Double Dragon II - The Revenge (USA)', 'DuckTales (USA)',
        'Final Fantasy (USA)', 'Dragon Warrior (USA)', 'Tetris (Nintendo) (USA)',
        'Gradius (USA)', 'Bomberman II (USA)', 'Batman - The Video Game (USA)',
        "Chip 'n Dale Rescue Rangers (USA)", 'Adventure Island (USA)',
        "Ghosts 'n Goblins (USA)"
    ) },
    @{ Tag='SFC'; DirMatch='SFC*'; Keys=@(
        'Super Mario World (USA)',
        'The Legend of Zelda - A Link to the Past (USA)',
        'Super Metroid (USA)', 'Chrono Trigger (USA)', 'Final Fantasy III (USA)',
        'Street Fighter II Turbo (USA)', 'Super Mario Kart (USA)',
        'Donkey Kong Country (USA)', 'F-Zero (USA)',
        'Contra III - The Alien Wars (USA)', 'Mega Man X (USA)',
        'Kirby Super Star (USA)', 'Secret of Mana (USA)', 'Star Fox (USA)',
        'Super Castlevania IV (USA)',
        'Super Mario World 2 - Yoshi''s Island (USA)',
        'EarthBound (USA)', 'Super Punch-Out!! (USA)', 'Tetris Attack (USA)',
        'Pilotwings (USA)'
    ) },
    @{ Tag='MD'; DirMatch='MD*'; Keys=@(
        'Sonic the Hedgehog 2 (World)', 'Sonic the Hedgehog 3 (USA)',
        'Sonic & Knuckles (World)', 'Streets of Rage 2 (USA)',
        'Golden Axe (World)', 'Gunstar Heroes (USA)',
        'Contra - Hard Corps (USA)', 'Castlevania - Bloodlines (USA)',
        'Shining Force II (USA)', 'Phantasy Star IV (USA)',
        'Lightening Force', 'Aladdin (USA)', 'Mega Bomberman (USA)',
        'Comix Zone (USA)', 'Earthworm Jim (USA)', 'Vectorman (USA)',
        'Rocket Knight Adventures (USA)',
        'Shinobi III - Return of the Ninja Master (USA)',
        'ToeJam & Earl (USA)', 'Ecco the Dolphin (USA)'
    ) }
)

$report = @()
foreach ($s in $sets) {
    $srcDir = Get-ChildItem $Root -Directory |
        Where-Object { $_.Name -like $s.DirMatch } |
        Select-Object -First 1
    if (-not $srcDir) {
        $report += "$($s.Tag): SOURCE DIR NOT FOUND (match $($s.DirMatch))"
        continue
    }
    $outDir = Join-Path $Dest $s.Tag
    New-Item -ItemType Directory -Force -Path $outDir | Out-Null
    $hit = 0; $miss = @()
    foreach ($k in $s.Keys) {
        $f = Get-ChildItem $srcDir.FullName -File |
            Where-Object { $_.Name -like "*$k*" } |
            Sort-Object { if ($_.Name -like '*USA*') {0} elseif ($_.Name -like '*World*') {1} else {2} } |
            Select-Object -First 1
        if ($f) { Copy-Item $f.FullName $outDir; $hit++ }
        else { $miss += $k }
    }
    $report += "$($s.Tag): $hit/$($s.Keys.Count) copied -> $outDir"
    if ($miss.Count -gt 0) { $report += "  MISSING: " + ($miss -join ' | ') }
}

$report | ForEach-Object { Write-Host $_ }
