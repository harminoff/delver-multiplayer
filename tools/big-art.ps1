# A stand-in texture mod for tests: the monster sheets from the test copy's own delver.jar, enlarged by a
# whole number (each pixel a square of them), in test\game\mods\BigArtTest, where the game takes them over
# its own. For testing that the back views work on a texture mod's bigger cells. Made in the test copy only,
# never committed; -Remove takes it away again.
#
#   .\tools\big-art.ps1 -Scale 4
#   .\tools\big-art.ps1 -Remove
param(
    [int]$Scale = 2,
    [switch]$Remove
)
$ErrorActionPreference = 'Stop'
$game = Join-Path $PSScriptRoot '..\test\game'
$mod = Join-Path $game 'mods\BigArtTest'
if (Test-Path $mod) { Remove-Item -Recurse -Force $mod }
if ($Remove) {
    Write-Host "Removed $mod"
    return
}
if ($Scale -lt 2) { throw "Scale must be 2 or more" }
$jar = Join-Path $game 'delver.jar'
if (-not (Test-Path -LiteralPath $jar)) { throw "No test copy at $game (run tools\make-test-copy.ps1)" }

Add-Type -AssemblyName System.IO.Compression.FileSystem
Add-Type -AssemblyName System.Drawing
New-Item -ItemType Directory -Force $mod | Out-Null
$zip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $jar))
try {
    $names = 'entities.png', 'entities_boss.png', 'entities_cave.png', 'entities_dungeon.png', 'entities_sewer.png', 'entities_surprise.png', 'entities_undead.png'
    foreach ($name in $names) {
        $entry = $zip.GetEntry($name)
        if ($entry -eq $null) { throw "$name is not in $jar" }
        $stream = $entry.Open()
        $memory = New-Object System.IO.MemoryStream
        $stream.CopyTo($memory)
        $stream.Dispose()
        $memory.Position = 0
        $small = New-Object System.Drawing.Bitmap $memory
        $big = New-Object System.Drawing.Bitmap ($small.Width * $Scale), ($small.Height * $Scale), ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $g = [System.Drawing.Graphics]::FromImage($big)
        $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
        $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
        $g.CompositingMode = [System.Drawing.Drawing2D.CompositingMode]::SourceCopy
        $g.DrawImage($small, 0, 0, $big.Width, $big.Height)
        $g.Dispose()
        $big.Save((Join-Path $mod $name), [System.Drawing.Imaging.ImageFormat]::Png)
        Write-Host "$name $($small.Width)x$($small.Height) -> $($big.Width)x$($big.Height)"
        $big.Dispose()
        $small.Dispose()
        $memory.Dispose()
    }
} finally {
    $zip.Dispose()
}
Write-Host "Made $mod"
