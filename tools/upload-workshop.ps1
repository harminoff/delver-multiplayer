# Puts Delver Multiplayer on the Steam Workshop: makes the upload folder (tools\package-workshop.ps1, with its
# checks) and uploads it, with workshop\changenotes.txt as the change notes and workshop\description.txt as the
# description. It does what Delver's editor does from Mods > Upload Mod to Workshop, and the pasting on the item's
# page as well. Adapted from the Delver HD project's upload script.
#
#   .\tools\upload-workshop.ps1 -Plan                # uploads nothing, asks Steam nothing: says what would be sent
#   .\tools\upload-workshop.ps1 -Check               # uploads nothing: says what would be sent and what Steam has now
#   .\tools\upload-workshop.ps1 -Create              # the first upload: makes the item, FRIENDS-ONLY unless -Visibility says otherwise
#   .\tools\upload-workshop.ps1                      # every upload after that (the item's id is in mod\DelverMultiplayer\modInfo.json)
#   .\tools\upload-workshop.ps1 -Visibility public   # and show it to everyone (or friends, or private); without it, it stays as it is
#   The pictures in workshop\screenshots (screenshot-*.png) go on the item's page beside the preview, replacing
#   the ones an earlier upload put there. Needs Java 22 or later (one call goes straight to Steam's own DLL).
#   .\tools\upload-workshop.ps1 -NoDescription       # leave the description on Steam as it is
#
# Nothing is uploaded while workshop\loader-id.txt is empty: the page and README.txt tell players to run the installer of
# Harminoff's Mod Loader, and need its Workshop id ({LOADER_ID}).
#
# -Check and -Plan look at the upload folder as it is (run tools\package-workshop.ps1 first); an upload makes it
# afresh, so what goes up is what the code is now. Commit first.
#
# Steam must be running and signed in (not for -Plan): Steam itself is who uploads, with the account signed in
# there. No name or password is asked for. Close Delver first: the uploader uses the Steam library in the editor's
# jar (DelvEdit.jar), which can't reach Steam while the game has it open. It needs a JDK of version 9 or newer on
# the path (java and javac). See workshop\UPLOAD.md.
param(
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver",
    [string]$Folder,
    [string]$Title = 'Delver Multiplayer',
    [string]$Notes,
    [string]$Description,
    [string]$Screenshots,
    [ValidateSet('', 'public', 'friends', 'private')][string]$Visibility = '',
    [switch]$Create,
    [switch]$Check,
    [switch]$Plan,
    [switch]$NoPackage,
    [switch]$NoDescription
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$mod = Join-Path $root 'mod\DelverMultiplayer'
if (-not $Folder) { $Folder = Join-Path $root 'dist\Workshop\DelverMultiplayer' }
if (-not $Notes) { $Notes = Join-Path $root 'workshop\changenotes.txt' }
if (-not $Description) { $Description = Join-Path $root 'workshop\description.txt' }
if (-not $Screenshots) { $Screenshots = Join-Path $root 'workshop\screenshots' }
if ($Check -and $Plan) { throw "-Check or -Plan, not both" }
if ($Create -and ($Check -or $Plan)) { Write-Host "(-Create with -$(if ($Check) { 'Check' } else { 'Plan' }): nothing is made; it says what the first upload would send)" }

$editor = Join-Path $GameDir 'DelvEdit.jar'
if (-not (Test-Path -LiteralPath $editor)) { throw "$editor not found (pass -GameDir)" }

$loaderId = & (Join-Path $PSScriptRoot 'workshop\loader-id.ps1')
if (-not $loaderId -and -not $Check -and -not $Plan) { throw "workshop\loader-id.txt is empty: put the Workshop id of Harminoff's Mod Loader in it first (the page tells players to run its installer)" }

# A check looks at the folder as it is; an upload makes it afresh.
if (-not $Check -and -not $Plan -and -not $NoPackage) {
    & (Join-Path $PSScriptRoot 'package-workshop.ps1') -OutDir $Folder -GameDir $GameDir
    if ($LASTEXITCODE -ne 0) { throw "The upload folder did not pass its checks" }
}
if (-not (Test-Path -LiteralPath $Folder)) { throw "$Folder is not there yet: run tools\package-workshop.ps1" }

$work = Join-Path $root 'tools\workshop\build'
$classes = Join-Path $work 'classes'
$run = Join-Path $work 'run'
foreach ($dir in $classes, $run, (Join-Path $work 'tmp')) { New-Item -ItemType Directory -Force $dir | Out-Null }
& javac -Xlint:-options -Xlint:-deprecation -encoding UTF-8 -cp $editor -d $classes (Join-Path $PSScriptRoot 'workshop\WorkshopUpload.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }
# Steam's library looks for the game's id in the folder it is started from. Not written for -Plan, which never
# reaches Steam.
$appId = Join-Path $run 'steam_appid.txt'
if ($Plan) { if (Test-Path -LiteralPath $appId) { Remove-Item -LiteralPath $appId } }
else { [IO.File]::WriteAllText($appId, '249630') }

$arguments = @('--folder', $Folder, '--title', $Title, '--notes', $Notes)
if (-not $NoDescription) { $arguments += @('--description', $Description) }
if ($loaderId) { $arguments += @('--loader-id', $loaderId) }
if ($Visibility) { $arguments += @('--visibility', $Visibility) }
if ($Screenshots -and (Test-Path -LiteralPath $Screenshots)) { $arguments += @('--screenshots', $Screenshots) }
if ($Create) { $arguments += '--create' }
if ($Check) { $arguments += '--check' }
if ($Plan) { $arguments += '--plan' }

$had = Test-Path -LiteralPath (Join-Path $Folder 'modInfo.json')
Push-Location $run
try {
    # Its own temporary folder: Steam's library is unpacked there, and the game or the editor may have theirs open.
    & java --enable-native-access=ALL-UNNAMED "-Djava.io.tmpdir=$(Join-Path $work 'tmp')" -cp "$classes;$editor" WorkshopUpload @arguments
    $code = $LASTEXITCODE
} finally {
    Pop-Location
}

# A new item's id is kept with the mod, so that the next upload updates the same item: commit it. Also when
# something after the making of the item went wrong, or the next try would make a second one.
$info = Join-Path $Folder 'modInfo.json'
if (-not $had -and (Test-Path -LiteralPath $info)) {
    Copy-Item -LiteralPath $info -Destination (Join-Path $mod 'modInfo.json') -Force
    "The new item's id is in mod\DelverMultiplayer\modInfo.json now: commit it."
}
if ($code -ne 0) { throw "The upload did not go through (exit code $code)" }
