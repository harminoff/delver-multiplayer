# Builds the setup launcher: setup\build\DelverMultiplayerSetup.jar, for Java 8 (the Java that comes with Delver).
#
#   .\tools\workshop\build-setup.ps1
#   .\tools\workshop\build-setup.ps1 -GameDir "D:\SteamLibrary\steamapps\common\Delver" -Version "Delver Multiplayer 0.1.0"
#
# The jar holds the setup's classes (setup\src), version.txt, and the code mod loader's two classes compiled
# against the game's untouched jar (setup\loader\src, a copy of the Delver HD project's loader) under loader\,
# from where the setup copies them into delver.jar. None of the game's own code goes into it.
# It needs a JDK of version 9 or later (javac --release 8, and jar) on the path.
param(
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$Version = 'Delver Multiplayer (version not given)'
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$gameJar = Join-Path $GameDir 'delver.jar.original'
if (-not (Test-Path -LiteralPath $gameJar)) { $gameJar = Join-Path $GameDir 'delver.jar' }
if (-not (Test-Path -LiteralPath $gameJar)) { throw "delver.jar not found in $GameDir (pass -GameDir)" }

$build = Join-Path $repo 'setup\build'
if (Test-Path $build) { Remove-Item -Recurse -Force $build }
$classes = Join-Path $build 'classes'
$loader = Join-Path $classes 'loader'
New-Item -ItemType Directory -Force $classes, $loader | Out-Null

# The loader, exactly as the Delver HD project compiles it (tools\build-app.ps1 there), so the classes are the same.
$sources = @(Get-ChildItem -Recurse -Filter *.java (Join-Path $repo 'setup\loader\src') | ForEach-Object { $_.FullName })
& javac -Xlint:-options --release 8 -encoding UTF-8 -cp $gameJar -d $loader @sources
if ($LASTEXITCODE -ne 0) { throw "javac (loader) failed with exit code $LASTEXITCODE" }

# The setup itself needs nothing but the JDK.
$sources = @(Get-ChildItem -Recurse -Filter *.java (Join-Path $repo 'setup\src') | ForEach-Object { $_.FullName })
& javac -Xlint:-options --release 8 -encoding UTF-8 -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw "javac (setup) failed with exit code $LASTEXITCODE" }
[IO.File]::WriteAllText((Join-Path $classes 'version.txt'), "$Version`n")

$jar = Join-Path $build 'DelverMultiplayerSetup.jar'
& jar --create --file $jar --main-class delvermpsetup.Setup -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE" }
$jar
