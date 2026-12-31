# Makes the folder to upload to the Steam Workshop: Delver Multiplayer as a subscriber gets it.
#
#   .\tools\package-workshop.ps1                  # writes dist\Workshop\DelverMultiplayer and checks it
#   .\tools\package-workshop.ps1 -OutDir D:\up    # somewhere else
#
# What goes in, and nothing else:
#   java\main.txt, java\delvermp\*.class   the mod's code, compiled by tools\build.ps1 (no source)
#   backs\backs.txt, backs\back_*.png     the back sheets drawn for the game's own monster sheets, and their list
#   setup\DelverMultiplayerSetup.jar       the setup launcher the launch options of players from before 0.6.2 run (tools\workshop\build-setup.ps1):
#                                          always there, at this place, or their Delver does not start
#   modPreview.png                         workshop\modPreview.png (the title picture, made from a test game's screens; MakePreview.java draws a stand-in if it is missing)
#   README.txt                             workshop\README.txt, with the item's id filled in once there is one
#   version.txt                            which build this is
#   modInfo.json                           only once the item exists: the id the first upload wrote
#
# The first upload (tools\upload-workshop.ps1 -Create) writes modInfo.json into this folder with the item's id and
# copies it to mod\DelverMultiplayer\modInfo.json: commit that, so later uploads update the same item. This script
# carries it over from either place. The version is the first "## " heading of CHANGELOG.md.
#
# Lines of workshop\README.txt and workshop\description.txt that start with ";;" are notes for whoever edits them:
# they are left out of what players see. {ITEM_ID} in them is the Workshop item's id, and {LOADER_ID} the id of
# Harminoff's Mod Loader, from workshop\loader-id.txt: while that is empty the folder is made, for trying, but
# tools\upload-workshop.ps1 won't upload it.
param(
    [string]$OutDir,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) { $OutDir = Join-Path $repo 'dist\Workshop\DelverMultiplayer' }
$mod = Join-Path $repo 'mod\DelverMultiplayer'
$java8 = Join-Path $GameDir 'jre-x64-windows\bin\java.exe'
if (-not (Test-Path -LiteralPath $java8)) { throw "The game's own Java is not at $java8 (pass -GameDir)" }

Push-Location $repo
try {
    $commit = (git rev-parse --short HEAD).Trim()
    $dirty = git status --porcelain -- mod setup workshop tools CHANGELOG.md
    if ($dirty) {
        Write-Host "Note: there are changes not committed; they ARE in this build (it is made from the working copy):"
        $dirty | ForEach-Object { Write-Host "   $_" }
        $commit += ' with changes not committed'
    }
} finally {
    Pop-Location
}

# The version: "## 0.1.0 (2026-12-12)" at the top of CHANGELOG.md.
$heading = Select-String -LiteralPath (Join-Path $repo 'CHANGELOG.md') -Pattern '^##\s+(\S+)' | Select-Object -First 1
if (-not $heading) { throw "CHANGELOG.md has no '## <version>' heading" }
$number = $heading.Matches[0].Groups[1].Value
$version = "Delver Multiplayer $number, built $((Get-Date).ToString('yyyy-MM-dd HH:mm')), commit $commit"

# The Workshop id from an earlier upload: committed with the mod, or still only in the upload folder.
$kept = $null
$id = $null
foreach ($candidate in @((Join-Path $mod 'modInfo.json'), (Join-Path $OutDir 'modInfo.json'))) {
    if (-not (Test-Path -LiteralPath $candidate)) { continue }
    $text = Get-Content -LiteralPath $candidate -Raw
    $at = [regex]::Match($text, '"?workshopId"?\s*:\s*"?(\d+)')
    if ($at.Success) { $kept = $text; $id = $at.Groups[1].Value; break }
}

$loaderId = & (Join-Path $PSScriptRoot 'workshop\loader-id.ps1')

function Fill([string]$text) {
    # Notes for editors out, the ids in.
    $lines = ($text -replace "`r`n", "`n") -split "`n" | Where-Object { $_ -notmatch '^\s*;;' }
    $filled = ($lines -join "`n").Trim() + "`n"
    if ($id) { $filled = $filled.Replace('{ITEM_ID}', $id) }
    if ($loaderId) { $filled = $filled.Replace('{LOADER_ID}', $loaderId) }
    return $filled
}

# Build the mod and the setup afresh, so what goes up is what the code is now.
& (Join-Path $PSScriptRoot 'build.ps1') -GameDir $GameDir | Out-Null
$setupJar = & (Join-Path $PSScriptRoot 'workshop\build-setup.ps1') -GameDir $GameDir -Version $version
$preview = Join-Path $repo 'workshop\modPreview.png'
if (-not (Test-Path -LiteralPath $preview)) {
    & java (Join-Path $PSScriptRoot 'workshop\MakePreview.java') $preview
    if ($LASTEXITCODE -ne 0) { throw "MakePreview failed" }
}

if (Test-Path -LiteralPath $OutDir) { Remove-Item -LiteralPath $OutDir -Recurse -Force }
New-Item -ItemType Directory -Force (Join-Path $OutDir 'java'), (Join-Path $OutDir 'setup') | Out-Null
# The mod's java folder: its main.txt and the compiled classes, nothing else.
$javaIn = Join-Path $mod 'java'
Copy-Item -LiteralPath (Join-Path $javaIn 'main.txt') -Destination (Join-Path $OutDir 'java')
Get-ChildItem -Recurse -File -Filter *.class $javaIn | ForEach-Object {
    $relative = $_.FullName.Substring($javaIn.Length + 1)
    $target = Join-Path (Join-Path $OutDir 'java') $relative
    New-Item -ItemType Directory -Force (Split-Path -Parent $target) | Out-Null
    Copy-Item -LiteralPath $_.FullName -Destination $target
}
# The shipped back sheets: their list and the pictures, nothing else from the backs folder.
$backsIn = Join-Path $mod 'backs'
$backsOut = Join-Path $OutDir 'backs'
New-Item -ItemType Directory -Force $backsOut | Out-Null
Copy-Item -LiteralPath (Join-Path $backsIn 'backs.txt') -Destination $backsOut
Get-ChildItem -File -Filter 'back_*.png' $backsIn | ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $backsOut }
Copy-Item -LiteralPath $setupJar -Destination (Join-Path $OutDir 'setup\DelverMultiplayerSetup.jar')
Copy-Item -LiteralPath $preview -Destination (Join-Path $OutDir 'modPreview.png')
$utf8 = New-Object System.Text.UTF8Encoding($false)
$readme = Fill ([IO.File]::ReadAllText((Join-Path $repo 'workshop\README.txt')))
[IO.File]::WriteAllText((Join-Path $OutDir 'README.txt'), ($readme -replace "`n", "`r`n"), $utf8)
[IO.File]::WriteAllText((Join-Path $OutDir 'version.txt'), "$version`r`n", $utf8)
if ($kept) { [IO.File]::WriteAllText((Join-Path $OutDir 'modInfo.json'), $kept, $utf8) }

# ---- Checks -----------------------------------------------------------------------------------------------
$problems = New-Object System.Collections.Generic.List[string]
$warnings = New-Object System.Collections.Generic.List[string]

foreach ($must in @('java\main.txt', 'java\delvermp\Main.class', 'backs\backs.txt', 'setup\DelverMultiplayerSetup.jar', 'modPreview.png', 'README.txt', 'version.txt')) {
    if (-not (Test-Path -LiteralPath (Join-Path $OutDir $must))) { $problems.Add("missing $must") }
}
if (-not $loaderId) { $warnings.Add("workshop\loader-id.txt is empty, so README.txt still says {LOADER_ID}: this folder is for trying only, and upload-workshop.ps1 refuses it") }
if (-not (Select-String -LiteralPath (Join-Path $OutDir 'java\main.txt') -Pattern '^\s*delvermp\.Main\s*$' -Quiet)) { $problems.Add("java\main.txt does not name delvermp.Main") }

# Nothing but what is listed at the top: no source, no test scripts, logs, saves or identity files.
$files = @(Get-ChildItem -Recurse -File $OutDir)
foreach ($file in $files) {
    $relative = $file.FullName.Substring($OutDir.Length + 1)
    $allowed = ($relative -match '^java\\main\.txt$') -or ($relative -match '^java\\.+\.class$') -or
               ($relative -eq 'backs\backs.txt') -or ($relative -match '^backs\\back_[^\\]+\.png$') -or
               ($relative -in @('setup\DelverMultiplayerSetup.jar', 'modPreview.png', 'README.txt', 'version.txt')) -or
               ($relative -eq 'modInfo.json' -and $kept)
    if (-not $allowed) { $problems.Add("does not belong in the upload: $relative") }
}

# Every class for Java 8 (class file version 52 or lower): the mod's, and the setup jar's (its own and the loader's).
function ClassVersion([byte[]]$bytes) {
    if ($bytes.Length -lt 8 -or $bytes[0] -ne 0xCA -or $bytes[1] -ne 0xFE -or $bytes[2] -ne 0xBA -or $bytes[3] -ne 0xBE) { return -1 }
    return [int]$bytes[6] * 256 + [int]$bytes[7]
}
$classCount = 0
foreach ($class in ($files | Where-Object { $_.Extension -eq '.class' })) {
    $classCount++
    $v = ClassVersion ([IO.File]::ReadAllBytes($class.FullName))
    if ($v -lt 0 -or $v -gt 52) { $problems.Add("$($class.Name) is not a Java 8 class (class file version $v)") }
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead((Join-Path $OutDir 'setup\DelverMultiplayerSetup.jar'))
$loaderHashes = @{}
try {
    foreach ($entry in $zip.Entries) {
        if (-not $entry.FullName.EndsWith('.class')) { continue }
        $stream = $entry.Open()
        $memory = New-Object IO.MemoryStream
        try { $stream.CopyTo($memory) } finally { $stream.Close() }
        $bytes = $memory.ToArray()
        $v = ClassVersion $bytes
        if ($v -lt 0 -or $v -gt 52) { $problems.Add("the setup jar's $($entry.FullName) is not a Java 8 class (class file version $v)") }
        if ($entry.FullName.StartsWith('loader/')) {
            $sha = [Security.Cryptography.SHA256]::Create()
            $loaderHashes[$entry.FullName] = (($sha.ComputeHash($bytes) | ForEach-Object { $_.ToString('x2') }) -join '')
        }
    }
} finally {
    $zip.Dispose()
}

# The loader must be Delver HD's, unchanged (see setup\loader\FROM.txt).
$expected = @{
    'loader/delvermods/loader/Boot.class'   = 'dddceeecc1585cdd3c0b328fc051ecd608071d0eb10461ab1b5350d01b7ea879'
    'loader/delvermods/loader/Loader.class' = 'd1e914907301c05957051f886b2de7c0c920f5340a2ce8dd0c8b517f95aa954c'
}
foreach ($name in $expected.Keys) {
    if (-not $loaderHashes.ContainsKey($name)) { $problems.Add("the setup jar lacks $name") }
    elseif ($loaderHashes[$name] -ne $expected[$name]) {
        $warnings.Add("$name is not byte for byte the class Delver HD installs (sha256 $($loaderHashes[$name])); Delver HD's setup would put its own in place of it. A different javac? See setup\loader\FROM.txt.")
    }
}
$hdLoader = & (Join-Path $PSScriptRoot 'find-repo.ps1') 'delver-texture-mods', 'Delver Texture Mods'
if ($hdLoader) { $hdLoader = Join-Path $hdLoader 'tools\modloader\src\delvermods\loader' }
if ($hdLoader -and (Test-Path -LiteralPath $hdLoader)) {
    foreach ($name in @('Boot.java', 'Loader.java')) {
        $ours = ([IO.File]::ReadAllText((Join-Path $repo "setup\loader\src\delvermods\loader\$name"))) -replace "`r`n", "`n"
        $theirs = ([IO.File]::ReadAllText((Join-Path $hdLoader $name))) -replace "`r`n", "`n"
        if ($ours -ne $theirs) { $problems.Add("setup\loader\src\delvermods\loader\$name is not the same as the Delver HD project's ($hdLoader): they must stay identical") }
    }
} else {
    $warnings.Add("the Delver HD project (delver-texture-mods) is not beside this repository, so the loader's source was not compared with it")
}

# The back sheets: a picture for every line of backs.txt, and a line for every picture (one without is never used).
$listed = @{}
foreach ($line in (Get-Content -LiteralPath (Join-Path $backsOut 'backs.txt'))) {
    $text = $line.Trim()
    if (-not $text -or $text.StartsWith('#')) { continue }
    $parts = $text -split '\s+'
    if ($parts.Count -ne 4 -or $parts[1] -notmatch '^\d+$' -or $parts[2] -notmatch '^\d+$' -or $parts[3] -notmatch '^[0-9a-fA-F]{8}$') {
        $problems.Add("backs\backs.txt has a line that is not SHEET WIDTH HEIGHT CRC: $text")
        continue
    }
    $listed[$parts[0]] = $true
    $picture = Join-Path $backsOut "back_$($parts[0]).png"
    if (-not (Test-Path -LiteralPath $picture)) { $problems.Add("backs\backs.txt lists $($parts[0]) but there is no backs\back_$($parts[0]).png") }
    else {
        $head = [IO.File]::ReadAllBytes($picture)
        $pw = ([int]$head[16] -shl 24) -bor ([int]$head[17] -shl 16) -bor ([int]$head[18] -shl 8) -bor [int]$head[19]
        $ph = ([int]$head[20] -shl 24) -bor ([int]$head[21] -shl 16) -bor ([int]$head[22] -shl 8) -bor [int]$head[23]
        if ($head[1] -ne 0x50 -or $pw -ne [int]$parts[1] -or $ph -ne [int]$parts[2]) { $problems.Add("backs\back_$($parts[0]).png is not a $($parts[1]) by $($parts[2]) PNG, as backs\backs.txt says") }
    }
}
foreach ($picture in (Get-ChildItem -File -Filter 'back_*.png' $backsOut)) {
    $sheet = $picture.BaseName.Substring(5)
    if (-not $listed.ContainsKey($sheet)) { $warnings.Add("backs\$($picture.Name) has no line in backs\backs.txt, so the game never uses it") }
}
$backsListed = $listed.Count

# The preview: a PNG, square, under a megabyte (Steam takes no more).
$png = [IO.File]::ReadAllBytes((Join-Path $OutDir 'modPreview.png'))
if ($png.Length -ge 1MB) { $problems.Add("modPreview.png is $($png.Length) bytes; Steam takes under 1 MB") }
if ($png.Length -lt 24 -or $png[1] -ne 0x50 -or $png[2] -ne 0x4E -or $png[3] -ne 0x47) { $problems.Add("modPreview.png is not a PNG") }
else {
    $w = ([int]$png[16] -shl 24) -bor ([int]$png[17] -shl 16) -bor ([int]$png[18] -shl 8) -bor [int]$png[19]
    $h = ([int]$png[20] -shl 24) -bor ([int]$png[21] -shl 16) -bor ([int]$png[22] -shl 8) -bor [int]$png[23]
    if ($w -ne $h) { $problems.Add("modPreview.png is $w by $h, not square") }
}

# The texts: the id in them once there is one, and the description short enough for Steam.
if ($id -and $readme.Contains('{ITEM_ID}')) { $problems.Add("README.txt still has {ITEM_ID} in it") }
$description = Fill ([IO.File]::ReadAllText((Join-Path $repo 'workshop\description.txt')))
$descriptionBytes = [Text.Encoding]::UTF8.GetByteCount($description.Trim())
if ($descriptionBytes -ge 8000) { $problems.Add("workshop\description.txt is $descriptionBytes bytes; Steam takes under 8000") }

# The setup jar runs on the game's own Java 8, and says what it would do (it changes nothing).
$checkOut = & $java8 -jar (Join-Path $OutDir 'setup\DelverMultiplayerSetup.jar') --game $GameDir check 2>&1 | Out-String
if ($LASTEXITCODE -ne 0 -or $checkOut -notmatch 'Loader carried by this setup: Boot\.class') {
    $problems.Add("the setup jar's check did not run on the game's Java 8 (exit code $LASTEXITCODE):`n$checkOut")
}

$size = ($files | Measure-Object Length -Sum).Sum
Write-Host ""
Write-Host "Upload folder: $OutDir"
foreach ($file in ($files | Sort-Object FullName)) {
    $relative = $file.FullName.Substring($OutDir.Length + 1)
    if ($relative -match '^java\\.+\.class$') { continue }
    Write-Host ("  {0,-40} {1,10:N0} bytes" -f $relative, $file.Length)
}
$classBytes = ($files | Where-Object { $_.Extension -eq '.class' } | Measure-Object Length -Sum).Sum
Write-Host ("  {0,-40} {1,10:N0} bytes in {2} classes" -f 'java\...\*.class', $classBytes, $classCount)
Write-Host ("Size: {0:N0} KB in {1} files" -f ($size / 1KB), $files.Count)
Write-Host "Shipped back sheets: $backsListed listed in backs\backs.txt"
Write-Host "Build: $version"
if ($id) { Write-Host "Workshop item: $id" } else { Write-Host "Workshop item: none yet (the first upload makes one; README.txt keeps {ITEM_ID} until then)" }
Write-Host "Setup check on the game's Java 8:"
$checkOut.TrimEnd() -split "`r?`n" | ForEach-Object { Write-Host "  $_" }
foreach ($warning in $warnings) { Write-Host "WARNING: $warning" }
if ($problems.Count -gt 0) {
    foreach ($problem in $problems) { Write-Host "PROBLEM: $problem" }
    exit 1
}
Write-Host "Checked: everything is there and nothing else, no source, every class is Java 8, every listed back sheet is there at its size, the loader is Delver HD's, the preview is a square PNG under 1 MB, the setup runs."
exit 0
