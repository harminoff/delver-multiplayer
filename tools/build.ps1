# Compiles the mod's code (mod\DelverMultiplayer\src) into mod\DelverMultiplayer\java, where the code mod
# loader looks for it, and with -Install copies the whole mod into a game's mods folder.
#
#   .\tools\build.ps1
#   .\tools\build.ps1 -Install
#   .\tools\build.ps1 -Install -InstallTo C:\some\copy\of\Delver
param(
    [switch]$Install,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$InstallTo = $GameDir
)
$ErrorActionPreference = 'Stop'
$mod = Join-Path $PSScriptRoot '..\mod\DelverMultiplayer'
$jar = Join-Path $GameDir 'delver.jar.original'
if (-not (Test-Path -LiteralPath $jar)) { $jar = Join-Path $GameDir 'delver.jar' }
if (-not (Test-Path -LiteralPath $jar)) { throw "delver.jar not found in $GameDir (pass -GameDir)" }

$out = Join-Path $mod 'java'
$old = Join-Path $out 'delvermp'
if (Test-Path $old) { Remove-Item -Recurse -Force $old }
$sources = Get-ChildItem -Recurse -Filter *.java (Join-Path $mod 'src') | ForEach-Object { $_.FullName }
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp $jar -d $out @sources
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
Write-Host "Built $out"

if ($Install) {
    $target = Join-Path $InstallTo 'mods\DelverMultiplayer'
    if (Test-Path $target) { Remove-Item -Recurse -Force $target }
    Copy-Item -Recurse $mod $target
    Write-Host "Installed to $target"
}
