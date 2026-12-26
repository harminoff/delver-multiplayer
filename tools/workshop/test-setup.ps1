# Tests the setup launcher (DelverMultiplayerSetup.jar) against a stand-in Steam library, never the real one:
#
#   test\steamlib\steamapps\common\Delver                        delver.jar (a copy of the game's untouched jar),
#                                                                the game's Java, delver.exe (a copy of the game's
#                                                                launcher), save\options.txt (windowed, silent);
#                                                                no steam_appid.txt, so no game here talks to Steam
#   test\steamlib\steamapps\workshop\content\249630\9999         the packaged Workshop folder (dist\Workshop\...)
#
#   .\tools\workshop\test-setup.ps1                 # every scenario (runs the real game five times, about a minute each)
#   .\tools\workshop\test-setup.ps1 -Only 2,3,4     # some of them
#   .\tools\workshop\test-setup.ps1 -NoGame         # only those that need no real game
#
# Scenario 12 has the way Harminoff's Mod Loader gets in (delver.l4j.ini and an agent's jar) with a stand-in for its jar
# (setup\test\StandInAgent.java), not the loader itself.
#
# Run tools\package-workshop.ps1 first. "The game" in most scenarios is FakeDelver (setup\test), which notes that it
# was started and exits; scenarios 1, 9, 11 and 12 start the real game from the stand-in library. Scenario 1 starts it
# through StandInWorkshop (setup\test), which makes the game see the stand-in Workshop folder as a subscribed item
# without Steam. Output: test\setup-test.txt as well as the console.
param(
    [int[]]$Only,
    [switch]$NoGame,
    [string]$GameDir = "C:\Program Files (x86)\Steam\steamapps\common\Delver"
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$test = Join-Path $repo 'test'
$lib = Join-Path $test 'steamlib\steamapps'
$game = Join-Path $lib 'common\Delver'
$item = Join-Path $lib 'workshop\content\249630\9999'
$package = Join-Path $repo 'dist\Workshop\DelverMultiplayer'
$java8 = Join-Path $game 'jre-x64-windows\bin\java.exe'
$javaw8 = Join-Path $game 'jre-x64-windows\bin\javaw.exe'
$setup = Join-Path $item 'setup\DelverMultiplayerSetup.jar'
$classes = Join-Path $test 'setup-test-classes'
$fakeLog = Join-Path $test 'fake-delver.log'
$untouched = Join-Path $test 'untouched-delver.jar'
$transcript = Join-Path $test 'setup-test.txt'
$results = New-Object System.Collections.Generic.List[string]

if (-not (Test-Path -LiteralPath $package)) { throw "Run tools\package-workshop.ps1 first" }
New-Item -ItemType Directory -Force $game, (Join-Path $game 'save'), $classes | Out-Null
"Setup launcher tests, $(Get-Date)" | Set-Content -Encoding UTF8 $transcript

function Say([string]$text) { Write-Host $text; Add-Content -Encoding UTF8 -LiteralPath $transcript -Value $text }
function Sha([string]$path) { if (Test-Path -LiteralPath $path) { (Get-FileHash -Algorithm SHA256 -LiteralPath $path).Hash.Substring(0, 16).ToLower() } else { '(none)' } }
function Result([int]$n, [bool]$ok, [string]$what) {
    $line = ("{0} {1,2}: {2}" -f $(if ($ok) { 'PASS' } else { 'FAIL' }), $n, $what)
    $results.Add($line); Say $line
}
function Want([int]$n) { return (-not $Only -or $Only -contains $n) }

# ---- The stand-in library ----------------------------------------------------------------------------------
if (-not (Test-Path -LiteralPath $untouched)) { Copy-Item -LiteralPath (Join-Path $GameDir 'delver.jar.original') -Destination $untouched }
if (-not (Test-Path -LiteralPath (Join-Path $game 'jre-x64-windows'))) { Copy-Item -Recurse (Join-Path $GameDir 'jre-x64-windows') $game }
if (-not (Test-Path -LiteralPath (Join-Path $game 'delver.exe'))) { Copy-Item (Join-Path $GameDir 'delver.exe') $game }
[IO.File]::WriteAllText((Join-Path $game 'save\options.txt'), "{`n`"fullScreen`": false,`n`"musicVolume`": 0,`n`"sfxVolume`": 0,`n`"fpsLimit`": 60`n}`n")
if (Test-Path -LiteralPath (Join-Path $game 'steam_appid.txt')) { throw "The stand-in has a steam_appid.txt: it must not" }
if (Test-Path -LiteralPath $item) { Remove-Item -Recurse -Force $item }
New-Item -ItemType Directory -Force (Split-Path -Parent $item) | Out-Null
Copy-Item -Recurse $package $item
& javac -Xlint:-options --release 8 -encoding UTF-8 -d $classes (Join-Path $repo 'setup\test\StandInWorkshop.java') (Join-Path $repo 'setup\test\FakeDelver.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed" }
$env:DELVERMP_SETUP_NO_WINDOW = '1'
$env:FAKE_DELVER_LOG = $fakeLog
$env:DELVERMP_PORT = '47822'
Remove-Item Env:DELVERMP_TEST -ErrorAction SilentlyContinue
$U = Sha $untouched
Say "Untouched jar (the game's delver.jar.original): sha256 $U..."
Say "Setup: $(Sha $setup)...  ($setup)"

function Reset-Game {
    foreach ($name in @('delver.jar', 'delver.jar.original', 'multiplayer-setup-log.txt', 'modloader-log.txt', 'delver.jar.multiplayer-setup.tmp', 'delver.jar.original.multiplayer-setup.tmp', 'delver.l4j.ini', 'stand-in-agent.jar')) {
        $p = Join-Path $game $name
        if (Test-Path -LiteralPath $p) { Set-ItemProperty -LiteralPath $p -Name IsReadOnly -Value $false; Remove-Item -LiteralPath $p -Force }
    }
    $mods = Join-Path $game 'mods'
    if (Test-Path -LiteralPath $mods) { Remove-Item -Recurse -Force $mods }
    Copy-Item -LiteralPath $untouched -Destination (Join-Path $game 'delver.jar')
    if (Test-Path -LiteralPath $fakeLog) { Remove-Item -LiteralPath $fakeLog }
}

# Every file in the game folder (not the Java), with its size, time and hash: what "changes nothing" is checked against.
function Snapshot {
    (Get-ChildItem -File -LiteralPath $game | Sort-Object Name | ForEach-Object { "$($_.Name) $($_.Length) $($_.LastWriteTimeUtc.Ticks) $(Sha $_.FullName)" }) -join "`n"
}

function Quote([string]$a) { if ($a -match '[\s;"]') { '"' + $a + '"' } else { $a } }

# Runs the setup as Steam would (javaw, unless -Console), in a working folder, and waits for it (and the game).
function Run-Setup([string]$jar, [string]$cwd, [string[]]$words, [switch]$Console) {
    $all = @('-jar', $jar) + $words
    $line = ($all | ForEach-Object { Quote $_ }) -join ' '
    $out = Join-Path $test 'setup-stdout.txt'
    if ($Console) {
        $p = Start-Process -FilePath $java8 -ArgumentList $line -WorkingDirectory $cwd -Wait -PassThru -NoNewWindow -RedirectStandardOutput $out -RedirectStandardError (Join-Path $test 'setup-stderr.txt')
    } else {
        $p = Start-Process -FilePath $javaw8 -ArgumentList $line -WorkingDirectory $cwd -Wait -PassThru
    }
    return $p.ExitCode
}

function Show-Log([string]$path) {
    if (Test-Path -LiteralPath $path) { Get-Content -LiteralPath $path | ForEach-Object { Say "    | $_" } } else { Say "    (no $path)" }
}

function Fake([string]$tag) { return @($java8, '-cp', $classes, 'FakeDelver', $tag) }

function Game-Processes {
    $here = $game.ToLower()
    @(Get-CimInstance Win32_Process -Filter "Name='java.exe' OR Name='javaw.exe' OR Name='delver.exe'" | Where-Object { $_.ExecutablePath -and $_.ExecutablePath.ToLower().StartsWith($here) })
}
function Stop-StandInGames {
    # Only processes whose program is inside the stand-in library (in this worktree).
    foreach ($p in (Game-Processes)) { Say "    stopping process $($p.ProcessId) ($($p.ExecutablePath))"; Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue }
}

$jar = Join-Path $game 'delver.jar'
$backup = Join-Path $game 'delver.jar.original'
$log = Join-Path $game 'multiplayer-setup-log.txt'

# ---- 1. From the untouched jar: installs, keeps the original, starts the real game, which loads the mod from the Workshop folder
if ((Want 1) -and -not $NoGame) {
    Say "`n== 1. launch from the untouched jar; the real game from the stand-in library, the mod from the stand-in Workshop folder"
    Reset-Game
    Say "  before: delver.jar $(Sha $jar), delver.jar.original $(Sha $backup)"
    $env:DELVERMP_TEST = 'small,quit=15'
    $command = @($java8, '-cp', "delver.jar;$classes", 'StandInWorkshop', $item)
    $started = Get-Date
    $code = Run-Setup $setup $game (@('launch') + $command) -Console
    Remove-Item Env:DELVERMP_TEST
    Say ("  the setup returned {0} after {1:N0} s (it waits for the game)" -f $code, ((Get-Date) - $started).TotalSeconds)
    Say "  after:  delver.jar $(Sha $jar), delver.jar.original $(Sha $backup)"
    Say "  multiplayer-setup-log.txt:"; Show-Log $log
    Say "  modloader-log.txt (written by the loader in the game):"; Show-Log (Join-Path $game 'modloader-log.txt')
    $gameOut = Get-Content (Join-Path $test 'setup-stdout.txt') -ErrorAction SilentlyContinue
    Say "  the game's output, the lines about the stand-in, the loader and the mod's test helper:"
    $gameOut | Where-Object { $_ -match '\[stand-in\]|\[modloader\]|delvermp|Dev|quit' } | Select-Object -First 15 | ForEach-Object { Say "    > $_" }
    $loader = Get-Content -Raw (Join-Path $game 'modloader-log.txt') -ErrorAction SilentlyContinue
    $ok = ((Sha $backup) -eq $U) -and ((Sha $jar) -ne $U) -and ($loader -match [regex]::Escape("Loaded code from $item\java")) -and ($loader -match 'Started delvermp.Main') -and
          ((Get-Content -Raw $log) -match 'Put the code mod loader into delver.jar') -and ((Get-Content -Raw $log) -match 'Kept the game''s untouched jar')
    Result 1 $ok "untouched jar: loader installed, original kept byte for byte, the game started with delvermp.Main from the Workshop folder's java"
    $script:patched = Sha $jar
}

# ---- 2. A second launch changes nothing
if (Want 2) {
    Say "`n== 2. a second launch changes nothing"
    if (-not (Test-Path -LiteralPath $backup)) { Reset-Game; Run-Setup $setup $game (@('launch') + (Fake 'first')) | Out-Null }
    Remove-Item -LiteralPath $fakeLog -ErrorAction SilentlyContinue
    $before = Snapshot
    $code = Run-Setup $setup $game (@('launch') + (Fake 'second'))
    $after = (Snapshot) -split "`n" | Where-Object { $_ -notmatch '^multiplayer-setup-log.txt ' }
    $beforeKept = $before -split "`n" | Where-Object { $_ -notmatch '^multiplayer-setup-log.txt ' }
    Say "  files before and after (apart from the log):"; $beforeKept | ForEach-Object { Say "    $_" }
    Show-Log $log
    Say "  fake game:"; Show-Log $fakeLog
    $ok = ((Compare-Object $beforeKept $after) -eq $null) -and ((Get-Content -Raw $log) -match 'nothing to change') -and (Test-Path $fakeLog) -and $code -eq 0
    Result 2 $ok "second launch: delver.jar and delver.jar.original unchanged (size, time, hash), the game started, exit code $code"
}

# ---- 3. After a Delver update (the original jar back in place): repaired on the next start
if (Want 3) {
    Say "`n== 3. a Delver update or 'verify integrity' puts the untouched jar back: the next start repairs it"
    Reset-Game; Run-Setup $setup $game (@('launch') + (Fake 'install')) | Out-Null
    $first = Sha $jar
    Copy-Item -LiteralPath $untouched -Destination $jar -Force
    Say "  delver.jar replaced by the untouched jar: $(Sha $jar); delver.jar.original $(Sha $backup)"
    $code = Run-Setup $setup $game (@('launch') + (Fake 'after-update'))
    Show-Log $log
    $ok = ((Sha $backup) -eq $U) -and ((Sha $jar) -ne $U) -and ((Get-Content -Raw $log) -match 'Put the code mod loader into delver.jar') -and ((Get-Content -Raw $log) -match 'already the game''s untouched jar')
    Result 3 $ok "after an update: loader put back (delver.jar $(Sha $jar), the first install gave $first), delver.jar.original still $U"

    Say "`n== 3b. a NEWER game jar (the untouched one with one more file in it) arrives by an update"
    $newer = Join-Path $test 'newer-delver.jar'
    Copy-Item -LiteralPath $untouched -Destination $newer -Force
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $z = [IO.Compression.ZipFile]::Open($newer, 'Update')
    try { $e = $z.CreateEntry('stand-in-newer-version.txt'); $w = New-Object IO.StreamWriter($e.Open()); $w.Write('a newer Delver'); $w.Close() } finally { $z.Dispose() }
    $N = Sha $newer
    Copy-Item -LiteralPath $newer -Destination $jar -Force
    $code = Run-Setup $setup $game (@('launch') + (Fake 'newer'))
    Show-Log $log
    $z = [IO.Compression.ZipFile]::OpenRead($jar)
    try { $hasNewFile = @($z.Entries | Where-Object { $_.FullName -eq 'stand-in-newer-version.txt' }).Count -eq 1 } finally { $z.Dispose() }
    $ok = ((Sha $backup) -eq $N) -and $hasNewFile -and ((Get-Content -Raw $log) -match 'It is replaced by the current one')
    Result 3 $ok "newer game: delver.jar.original became the newer jar ($N), delver.jar patched from it (has its new file: $hasNewFile)"
}

# ---- 4. check changes nothing
if (Want 4) {
    Say "`n== 4. check changes nothing (from the untouched jar, and with the loader in)"
    Reset-Game
    $ok = $true
    foreach ($state in @('untouched', 'installed')) {
        if ($state -eq 'installed') { Run-Setup $setup $game (@('launch') + (Fake 'install')) | Out-Null; Remove-Item -LiteralPath $log }
        $before = Snapshot
        $code = Run-Setup $setup $game @('check') -Console
        $after = Snapshot
        Say "  $state, exit code $code, output:"; Show-Log (Join-Path $test 'setup-stdout.txt')
        $same = ($before -eq $after) -and -not (Test-Path -LiteralPath $log)
        Say "  every file in the game folder the same before and after, no log written: $same"
        $ok = $ok -and $same -and $code -eq 0
    }
    Result 4 $ok "check wrote, moved and deleted nothing, both from the untouched jar and with the loader in"
}

# ---- 5. uninstall puts the original back byte for byte
if (Want 5) {
    Say "`n== 5. uninstall"
    Reset-Game; Run-Setup $setup $game (@('launch') + (Fake 'install')) | Out-Null
    Say "  before: delver.jar $(Sha $jar), delver.jar.original $(Sha $backup)"
    $code = Run-Setup $setup $game @('uninstall') -Console
    Show-Log (Join-Path $test 'setup-stdout.txt')
    Say "  after:  delver.jar $(Sha $jar), delver.jar.original $(Sha $backup)"
    $code2 = Run-Setup $setup $game @('uninstall') -Console
    Say "  a second uninstall (exit code $code2):"; Show-Log (Join-Path $test 'setup-stdout.txt')
    $ok = ((Sha $jar) -eq $U) -and -not (Test-Path -LiteralPath $backup) -and $code -eq 0 -and $code2 -eq 0
    Result 5 $ok "uninstall: delver.jar is the untouched jar byte for byte ($(Sha $jar)), delver.jar.original moved back (gone)"
}

# ---- 6. A jar with the loader as Delver HD installed it is left alone, and Delver HD leaves ours alone
if (Want 6) {
    Say "`n== 6. Delver HD's loader is left alone, and ours satisfies Delver HD"
    Reset-Game
    Copy-Item -LiteralPath (Join-Path $GameDir 'delver.jar') -Destination $jar -Force
    Copy-Item -LiteralPath (Join-Path $GameDir 'delver.jar.original') -Destination $backup -Force
    Say "  a copy of the real game's delver.jar, patched by Delver HD's tools\install-loader.ps1: $(Sha $jar)"
    $before = Snapshot
    Run-Setup $setup $game (@('launch') + (Fake 'hd-patched')) | Out-Null
    $after = Snapshot
    Show-Log $log
    $keptA = ((($before -split "`n") | Where-Object { $_ -notmatch '^(multiplayer-setup-log|fake)' }) -join "`n") -eq ((($after -split "`n") | Where-Object { $_ -notmatch '^(multiplayer-setup-log|fake)' }) -join "`n")
    Result 6 $keptA "a jar patched by Delver HD's install-loader.ps1 is left exactly as it was"

    $hd = 'C:\Program Files (x86)\Steam\steamapps\workshop\content\249630\3848328436\DelverHD\DelverHD.jar'
    if (Test-Path -LiteralPath $hd) {
        Reset-Game
        $out = & $java8 -jar $hd --game $game install-loader 2>&1 | Out-String
        $hdPatched = Sha $jar
        Say "  Delver HD's own app (from its Workshop folder, run on the stand-in only) installed its loader: delver.jar $hdPatched $out"
        $before = Snapshot
        Run-Setup $setup $game (@('launch') + (Fake 'hd-app')) | Out-Null
        $after = Snapshot
        Show-Log $log
        $strip = { param($s) (($s -split "`n") | Where-Object { $_ -notmatch '^multiplayer-setup-log' }) -join "`n" }
        $keptB = (& $strip $before) -eq (& $strip $after)
        Result 6 $keptB "a jar patched by the DelverHD app's own launch code is left exactly as it was"

        Reset-Game
        Run-Setup $setup $game (@('launch') + (Fake 'ours')) | Out-Null
        $ours = Sha $jar
        $before = Snapshot
        $out = & $java8 -jar $hd --game $game install-loader 2>&1 | Out-String
        $status = & $java8 -jar $hd --game $game status 2>&1 | Select-Object -First 3 | Out-String
        $after = Snapshot
        Say "  then Delver HD's app, install-loader: '$($out.Trim())'; its status says: $($status.Trim())"
        Result 6 ($before -eq $after) "Delver HD's app finds our loader current and changes nothing (delver.jar $ours before and $(Sha $jar) after)"
    } else {
        Say "  (Delver HD's app is not subscribed on this PC; skipped)"
    }
}

# ---- 7. read-only delver.jar
if (Want 7) {
    Say "`n== 7. read-only delver.jar"
    Reset-Game
    Set-ItemProperty -LiteralPath $jar -Name IsReadOnly -Value $true
    $code = Run-Setup $setup $game (@('launch') + (Fake 'read-only'))
    Show-Log $log
    Say "  fake game:"; Show-Log $fakeLog
    $left = @(Get-ChildItem -LiteralPath $game -Filter '*.multiplayer-setup.tmp').Count
    $ok = ((Sha $jar) -eq $U) -and (Test-Path $fakeLog) -and ((Get-Content -Raw $log) -match 'read-only') -and $left -eq 0 -and -not (Test-Path -LiteralPath $backup)
    Result 7 $ok "read-only: explained in the log, delver.jar untouched, no backup or temporary file left, the game started anyway"
    Set-ItemProperty -LiteralPath $jar -Name IsReadOnly -Value $false
}

# ---- 8. delver.jar held open by another program
if (Want 8) {
    foreach ($share in @('Read', 'None')) {
        Say "`n== 8. delver.jar held open by another program (sharing: $share)"
        Reset-Game
        $holder = Start-Process -FilePath powershell -ArgumentList "-NoProfile -Command `"`$f=[IO.File]::Open('$jar','Open','Read','$share'); Start-Sleep 30; `$f.Close()`"" -WindowStyle Hidden -PassThru
        Start-Sleep 3
        $code = Run-Setup $setup $game (@('launch') + (Fake "locked-$share"))
        Stop-Process -Id $holder.Id -Force -ErrorAction SilentlyContinue
        Start-Sleep 1
        Show-Log $log
        Say "  fake game:"; Show-Log $fakeLog
        $left = @(Get-ChildItem -LiteralPath $game -Filter '*.multiplayer-setup.tmp').Count
        $ok = ((Sha $jar) -eq $U) -and (Test-Path $fakeLog) -and ((Get-Content -Raw $log) -match 'PROBLEM') -and $left -eq 0
        Result 8 $ok "held open ($share): explained in the log, delver.jar untouched, no temporary file left, the game started anyway (delver.jar.original: $(Sha $backup))"
    }
}

# ---- 9. the game already running from this folder
if ((Want 9) -and -not $NoGame) {
    Say "`n== 9. Delver already running from the folder (the real game, from the untouched jar)"
    Reset-Game
    $running = Start-Process -FilePath $javaw8 -ArgumentList '-jar delver.jar' -WorkingDirectory $game -PassThru
    Start-Sleep 10
    $code = Run-Setup $setup $game (@('launch') + (Fake 'while-running'))
    Show-Log $log
    Say "  fake game:"; Show-Log $fakeLog
    Stop-StandInGames
    $ok = ((Sha $jar) -eq $U) -and (Test-Path $fakeLog) -and ((Get-Content -Raw $log) -match 'seems to be running')
    Result 9 $ok "game running: nothing changed, explained, the game (fake) started anyway"
}

# ---- 10. no game folder to be found
if (Want 10) {
    Say "`n== 10. Delver's folder not found"
    Reset-Game
    $away = Join-Path $test 'elsewhere'
    if (Test-Path $away) { Remove-Item -Recurse -Force $away }
    New-Item -ItemType Directory -Force (Join-Path $away 'setup') | Out-Null
    $loneJar = Join-Path $away 'setup\DelverMultiplayerSetup.jar'
    Copy-Item -LiteralPath $setup -Destination $loneJar
    # A command whose program is outside any game folder (the JDK's java), from a working folder with no game.
    $jdk = (Get-Command java).Source
    $code = Run-Setup $loneJar $away @('launch', $jdk, '-cp', $classes, 'FakeDelver', 'no-game')
    $lonelog = Join-Path $away 'setup\multiplayer-setup-log.txt'
    Show-Log $lonelog
    Say "  fake game:"; Show-Log $fakeLog
    $ok = (Test-Path $fakeLog) -and ((Get-Content -Raw $lonelog) -match "Delver's folder was not found") -and ((Sha $jar) -eq $U)
    Result 10 $ok "no game folder: explained in a log beside the setup jar, the command started anyway, the stand-in game untouched"

    Say "`n== 10b. found from the setup's own place in the Steam library (working folder and command elsewhere)"
    Remove-Item -LiteralPath $fakeLog -ErrorAction SilentlyContinue
    $code = Run-Setup $setup $away @('launch', $jdk, '-cp', $classes, 'FakeDelver', 'own-place')
    Show-Log $log
    $ok = (Test-Path $fakeLog) -and ((Get-Content -Raw $log) -match 'beside this setup, in the same Steam library') -and ((Get-Content -Raw $log) -match 'Put the code mod loader')
    Result 10 $ok "the game's folder found from the Workshop folder the setup is in"
}

# ---- 11. no %command%: the real delver.exe; the mod also in the mods folder (warned about)
if ((Want 11) -and -not $NoGame) {
    Say "`n== 11. a line without %command%: the setup starts the stand-in's real delver.exe; a second copy of the mod in mods\ is warned about"
    Reset-Game
    New-Item -ItemType Directory -Force (Join-Path $game 'mods') | Out-Null
    Copy-Item -Recurse $item (Join-Path $game 'mods\DelverMultiplayer')
    $env:DELVERMP_TEST = 'small,quit=12'
    $code = Run-Setup $setup (Join-Path $test 'elsewhere') @('launch')
    # delver.exe may hand the game to Java and return: wait for the game itself.
    for ($i = 0; $i -lt 90 -and (Game-Processes).Count -gt 0; $i++) { Start-Sleep 1 }
    Remove-Item Env:DELVERMP_TEST
    if ((Game-Processes).Count -gt 0) { Say "  the game did not close by itself"; Stop-StandInGames }
    Show-Log $log
    Say "  modloader-log.txt:"; Show-Log (Join-Path $game 'modloader-log.txt')
    $loader = Get-Content -Raw (Join-Path $game 'modloader-log.txt') -ErrorAction SilentlyContinue
    $ok = ((Get-Content -Raw $log) -match 'no %command%') -and ((Get-Content -Raw $log) -match 'both copies would start') -and ($loader -match 'Started delvermp.Main')
    Result 11 $ok "no %command%: delver.exe started the patched game (delvermp.Main from mods\), and the second copy was warned about"
    Remove-Item -Recurse -Force (Join-Path $game 'mods')
}

# ---- 12. Harminoff's Mod Loader is in (delver.l4j.ini names an agent's jar): delver.jar stays the game's own
if (Want 12) {
    $agent = Join-Path $test 'stand-in-agent'
    if (Test-Path -LiteralPath $agent) { Remove-Item -Recurse -Force $agent }
    New-Item -ItemType Directory -Force (Join-Path $agent 'classes') | Out-Null
    & javac -Xlint:-options --release 8 -encoding UTF-8 -cp $untouched -d (Join-Path $agent 'classes') (Join-Path $repo 'setup\test\StandInAgent.java') (Join-Path $repo 'setup\loader\src\delvermods\loader\Loader.java')
    if ($LASTEXITCODE -ne 0) { throw "javac (stand-in agent) failed" }
    [IO.File]::WriteAllText((Join-Path $agent 'manifest.txt'), "Premain-Class: StandInAgent`n")
    & jar --create --file (Join-Path $agent 'stand-in-agent.jar') --manifest (Join-Path $agent 'manifest.txt') -C (Join-Path $agent 'classes') .
    if ($LASTEXITCODE -ne 0) { throw "jar (stand-in agent) failed" }
    $ini = Join-Path $game 'delver.l4j.ini'
    function Put-Agent { Copy-Item -LiteralPath (Join-Path $agent 'stand-in-agent.jar') -Destination $game; [IO.File]::WriteAllText($ini, "# kept`r`n-Dkept=1`r`n-javaagent:stand-in-agent.jar`r`n") }

    Say "`n== 12. the new loader is in by delver.l4j.ini: launch leaves delver.jar alone"
    Reset-Game; Put-Agent
    $before = Snapshot
    $code = Run-Setup $setup $game (@('launch') + (Fake 'agent'))
    $kept = (Compare-Object ($before -split "`n") ((Snapshot) -split "`n" | Where-Object { $_ -notmatch '^multiplayer-setup-log.txt ' })) -eq $null
    Show-Log $log
    $ok = $kept -and ((Sha $jar) -eq $U) -and -not (Test-Path -LiteralPath $backup) -and (Test-Path $fakeLog) -and ((Get-Content -Raw $log) -notmatch 'PROBLEM') -and $code -eq 0
    Result 12 $ok "new loader in: delver.jar and delver.l4j.ini untouched, no backup made, nothing complained of, the game started"

    Say "`n== 12b. delver.l4j.ini names a jar that is not there"
    Remove-Item -LiteralPath (Join-Path $game 'stand-in-agent.jar'), $fakeLog
    $code = Run-Setup $setup $game (@('launch') + (Fake 'agent-gone'))
    Show-Log $log
    $ok = ((Get-Content -Raw $log) -match 'which is not there') -and ((Get-Content -Raw $log) -match 'Put the code mod loader into delver.jar') -and (Test-Path $fakeLog)
    Result 12 $ok "the ini's jar missing: said so, the loader put into delver.jar, the command started"

    if (-not $NoGame) {
        foreach ($state in @('untouched', 'patched')) {
            Say "`n== 12c. the old line starting the real delver.exe with the new loader's way in, delver.jar $state"
            Reset-Game
            if ($state -eq 'patched') { Run-Setup $setup $game (@('launch') + (Fake 'patch')) | Out-Null }
            Put-Agent
            $was = Sha $jar
            New-Item -ItemType Directory -Force (Join-Path $game 'mods') | Out-Null
            Copy-Item -Recurse $package (Join-Path $game 'mods\DelverMultiplayer')
            $env:DELVERMP_TEST = 'small,quit=12'
            $code = Run-Setup $setup $game @('launch', (Join-Path $game 'delver.exe'))
            for ($i = 0; $i -lt 90 -and (Game-Processes).Count -gt 0; $i++) { Start-Sleep 1 }
            Remove-Item Env:DELVERMP_TEST
            if ((Game-Processes).Count -gt 0) { Say "  the game did not close by itself"; Stop-StandInGames }
            Show-Log $log
            Say "  modloader-log.txt:"; Show-Log (Join-Path $game 'modloader-log.txt')
            $starts = @(Select-String -LiteralPath (Join-Path $game 'modloader-log.txt') -Pattern 'Started delvermp.Main' -ErrorAction SilentlyContinue).Count
            Result 12 (((Sha $jar) -eq $was) -and $starts -eq 1) "delver.exe with the agent, delver.jar ${state}: unchanged by the setup, delvermp.Main started $starts time(s)"
        }
        Remove-Item -Recurse -Force (Join-Path $game 'mods')
    }
    Reset-Game
}

Remove-Item Env:DELVERMP_SETUP_NO_WINDOW, Env:FAKE_DELVER_LOG, Env:DELVERMP_PORT -ErrorAction SilentlyContinue
Say "`n== Summary"
$results | ForEach-Object { Say $_ }
if ($results | Where-Object { $_ -like 'FAIL*' }) { exit 1 }
exit 0
