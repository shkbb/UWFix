<#
.SYNOPSIS
    Робить знімки екрана UWFix для документації (docs\screenshots\en, docs\screenshots\uk).

.DESCRIPTION
    Створює демо-ігри з синтетичними файлами в target\demo (справжні ігри не змінюються)
    і запускає програму в демо-режимі: --demo (лаунчери не опитуються, у списку лише демо-ігри),
    --snapshot, --select, --action. Стан програми для демо зберігається в target\demo-home.
#>
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

& .\mvnw.cmd -B -q package -DskipTests
if ($LASTEXITCODE -ne 0) { throw 'Помилка збирання' }

$demoRoot = Join-Path $PSScriptRoot 'target\demo'
$demoHome = Join-Path $PSScriptRoot 'target\demo-home'

# Синтетичний файл: випадкові байти без 16:9 і задана кількість входжень 16:9 (float і double)
function New-DemoBinary([string]$relative, [int]$size, [int]$floats, [int]$doubles) {
    $path = Join-Path $demoRoot $relative
    New-Item -ItemType Directory -Force (Split-Path $path) | Out-Null
    $rnd = [System.Random]::new(42)
    $data = [byte[]]::new($size)
    $rnd.NextBytes($data)
    for ($i = 0; $i -lt $size; $i++) { if ($data[$i] -eq 0x39 -or $data[$i] -eq 0x1C) { $data[$i] = 0 } }
    $f = [BitConverter]::GetBytes([single](16.0 / 9.0))
    $d = [BitConverter]::GetBytes([double](16.0 / 9.0))
    for ($k = 1; $k -le $floats; $k++) { [Array]::Copy($f, 0, $data, [int]($k * $size / ($floats + 2)) -band -4, 4) }
    for ($k = 1; $k -le $doubles; $k++) { [Array]::Copy($d, 0, $data, ([int]($k * $size / ($doubles + 2)) -band -8) + 8, 8) }
    [System.IO.File]::WriteAllBytes($path, $data)
}

# 64-бітний файл Windows (PE) з секціями .text і .rdata, 16:9 розставлено як у witcher3.exe:
# присвоєння в коді (mov dword [rbx+0x138], 16/9), масив схожих чисел і константа,
# яку читають дві інструкції vmovss xmm1, [rip+…]
function New-DemoPe([string]$relative) {
    $path = Join-Path $demoRoot $relative
    New-Item -ItemType Directory -Force (Split-Path $path) | Out-Null
    $data = [byte[]]::new(200000)
    $w = [System.IO.BinaryWriter]::new([System.IO.MemoryStream]::new($data))
    function At([int]$offset) { $w.BaseStream.Position = $offset }
    At 0; $w.Write([byte[]](0x4D, 0x5A)); At 0x3C; $w.Write([int]0x80)
    At 0x80; $w.Write([int]0x00004550); At 0x86; $w.Write([int16]2); At 0x94; $w.Write([int16]0xF0)
    At 0x98; $w.Write([int16]0x20B); At (0x98 + 24); $w.Write([long]0x140000000)
    $table = 0x80 + 24 + 0xF0
    foreach ($s in @(@('.text', 0x1000, 0x400, 0x60000020), @('.rdata', 0x2000, 0x1400, 0x40000040))) {
        At $table; $w.Write([System.Text.Encoding]::ASCII.GetBytes($s[0]))
        At ($table + 8); $w.Write([int]0x1000); $w.Write([int]$s[1]); $w.Write([int]0x1000); $w.Write([int]$s[2])
        At ($table + 36); $w.Write([int]$s[3])
        $table += 40
    }
    $ratio = [single](16.0 / 9.0)
    At (0x500 - 6); $w.Write([byte[]](0xC7, 0x83, 0x38, 0x01, 0x00, 0x00)); $w.Write($ratio)
    $w.Write([byte[]](0xC6, 0x83, 0x3C, 0x01, 0x00, 0x00, 0x01))
    At (0x1500 - 8); foreach ($v in 1.8, 1.79, $ratio, 1.765, 1.753) { $w.Write([single]$v) }
    At (0x1800 - 8); foreach ($v in 1.75, 1.7714, $ratio, 1.8, 1.85) { $w.Write([single]$v) }
    # vmovss xmm1, [rip+disp] → константа (rva 0x2400); lea rax, [rip+disp] → початок масиву (rva 0x20F8)
    At 0x600; $w.Write([byte[]](0xC5, 0xFA, 0x10, 0x0D)); $w.Write([int](0x2400 - 0x1208))
    At 0x640; $w.Write([byte[]](0xC5, 0xFA, 0x10, 0x0D)); $w.Write([int](0x2400 - 0x1248))
    At 0x680; $w.Write([byte[]](0x48, 0x8D, 0x05)); $w.Write([int](0x20F8 - 0x1287))
    $w.Flush()
    [System.IO.File]::WriteAllBytes($path, $data)
}

function New-DemoGames {
    if (Test-Path $demoRoot) { Remove-Item -Recurse -Force $demoRoot }
    # Unreal Engine 4/5 — головний приклад
    New-DemoBinary 'Demo Ultra Game\DemoGame.exe' 300000 0 0
    New-DemoBinary 'Demo Ultra Game\DemoGame\Binaries\Win64\DemoGame-Win64-Shipping.exe' 24000000 31 2
    New-DemoBinary 'Demo Ultra Game\DemoGame\Binaries\Win64\DemoGameLauncher.exe' 2000000 4 0
    New-DemoBinary 'Demo Ultra Game\DemoGame\Binaries\Win64\GameplayPlugin.dll' 3000000 3 0
    New-DemoBinary 'Demo Ultra Game\Engine\Binaries\Win64\CrashReportClient.exe' 5000000 6 0
    # Unity (IL2CPP)
    New-DemoBinary 'Unity Adventure\UnityAdventure.exe' 650000 0 0
    New-DemoBinary 'Unity Adventure\UnityPlayer.dll' 9000000 2 0
    New-DemoBinary 'Unity Adventure\GameAssembly.dll' 7000000 5 0
    # Рушій на кшталт REDengine
    New-Item -ItemType Directory -Force (Join-Path $demoRoot 'Red Saga\content') | Out-Null
    New-DemoBinary 'Red Saga\bin\x64\redsaga.exe' 12000000 18 0
    New-DemoBinary 'Red Saga\bin\x64_dx12\redsaga.exe' 13000000 19 0
    # Як The Witcher 3: 16:9 у коді та в таблицях даних (знімок діалогу «Місця з 16:9»)
    New-Item -ItemType Directory -Force (Join-Path $demoRoot 'Witcher Demo\content') | Out-Null
    New-DemoPe 'Witcher Demo\bin\x64_dx12\witcher3.exe'
    # Онлайн-гра з античитом
    New-Item -ItemType Directory -Force (Join-Path $demoRoot 'Arena Shooter\EasyAntiCheat') | Out-Null
    New-DemoBinary 'Arena Shooter\Arena\Binaries\Win64\Arena-Win64-Shipping.exe' 8000000 7 0
}

function Reset-DemoState([string]$language) {
    if (Test-Path $demoHome) { Remove-Item -Recurse -Force $demoHome }
    New-Item -ItemType Directory -Force $demoHome | Out-Null
    $games = @('Demo Ultra Game', 'Unity Adventure', 'Red Saga', 'Witcher Demo', 'Arena Shooter') |
        ForEach-Object { @{ name = $_; path = (Join-Path $demoRoot $_) } }
    $state = @{ version = 1; language = $language; targetWidth = 3440; targetHeight = 1440;
                manualGames = $games; patches = @() } | ConvertTo-Json -Depth 5
    [System.IO.File]::WriteAllText((Join-Path $demoHome 'state.json'), $state, [System.Text.UTF8Encoding]::new($false))
}

function Snap([string]$file, [string[]]$extra) {
    $version = ([xml](Get-Content -Raw -Encoding UTF8 pom.xml)).project.version
    $javaArgs = @("-Duwfix.home=$demoHome", '--module-path', "target\uwfix-$version.jar;target\libs",
                  '-m', 'uwfix/ua.uwfix.Main', '--demo', "--snapshot=$file") + $extra
    & java @javaArgs
}

foreach ($language in 'en', 'uk') {
    $shots = Join-Path $PSScriptRoot "docs\screenshots\$language"
    New-Item -ItemType Directory -Force $shots | Out-Null
    New-DemoGames
    Reset-DemoState $language
    Snap (Join-Path $shots '01-main.png') @()
    Snap (Join-Path $shots '02-analysis.png') @('--select=Demo Ultra')
    Snap (Join-Path $shots '03-fixed.png') @('--select=Demo Ultra', '--action=fix')
    Snap (Join-Path $shots '04-restored.png') @('--select=Demo Ultra', '--action=restore')
    Snap (Join-Path $shots '05-anticheat.png') @('--select=Arena')
    Snap (Join-Path $shots '06-locations.png') @('--select=Witcher Demo', '--action=locations')
    Snap (Join-Path $shots '07-report.png') @('--action=checkall')
}
Write-Host 'Знімки збережено в docs\screenshots' -ForegroundColor Green
