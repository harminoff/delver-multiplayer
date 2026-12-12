# Delver Multiplayer

A code mod for [Delver](https://store.steampowered.com/app/249630/Delver/) 1.08 that puts two players in the
same level. This is a proof of concept: it answers "can two games share a level and see each other", and
nothing more yet.

## What it does

- One game hosts, one joins.
- The host sends the level it is standing in, the same bytes the game writes to a save. The joiner loads
  them in place of its own level and is put where the host stands.
- Each game sends where its player is twenty times a second, and shows the other player as a sprite (the
  thief from the game's own monster sheet).
- When the host changes level, it sends the new level and the joiner follows.

## What it does not do yet

- Each game runs its own monsters, doors, loot and traps. Only the players' positions are shared, so the two
  games drift apart as soon as anything happens.
- The other player can't be hit, and has no name, facing or animation.
- A joiner who takes stairs alone goes to a level of their own save and stays there until the host next
  changes level.
- Two players only. The connection is a plain TCP socket (port 47800): same PC, LAN, or a forwarded port.
  Steam lobbies and Steam P2P are in the game's jar and are the plan, behind `Link`.

## Needs a code mod loader

Delver 1.08 only loads data, art and shaders from mods. This mod is Java, so the game needs the code mod
loader from the Delver HD project (`tools\install-loader.ps1` there, or the Delver HD app's Setup page). Without
the loader the mod does nothing.

## Build and install

    .\tools\build.ps1 -Install

compiles `mod\DelverMultiplayer\src` against the game's jar (JDK 9 or later, targeting Delver's Java 8) and
copies the mod into the game's `mods` folder. `-InstallTo <folder>` installs into another copy of the game.

## Play

Both players start or continue a game, then:

| Key | |
|-----|---|
| F9  | host |
| F10 | join |
| F11 | stop |

The joiner connects to the address on the first line of `multiplayer-join.txt` beside `delver.jar`
(`host` or `host:port`), or to this PC when there is no such file.

**Join from a save slot you don't mind losing.** The joiner's game saves the host's level into its own slot.

## Testing without two people

`DELVERMP_TEST` switches on a helper (`Dev.java`) that starts a slot, hosts or joins, moves the player and
saves pictures; the options are listed at the top of that file. `tools/run-test.sh <name> "<options>"` starts
one game from a separate copy of the game in `test\game` (not committed), so the real saves are never touched.
Start the host, then the joiner a few seconds later:

    tools/run-test.sh host "slot=0,host,spin,descend=22,shot=C:/path/to/test/shots,quit=60"
    tools/run-test.sh join "slot=1,join,apart,walk,shot=C:/path/to/test/shots,quit=48"

Each game logs where its player is and where it shows the other every two seconds (`test\host.log`,
`test\join.log`).

The test copy is made by hand: `delver.jar` (with the loader) and `jre-x64-windows` from the Steam install, a
`save\options.txt` of `{"fullScreen": false, "musicVolume": 0, "sfxVolume": 0, "fpsLimit": 60}`, and this
mod (`tools\build.ps1 -Install -InstallTo <repo>\test\game`). It has no `steam_appid.txt`, so it loads no
Workshop mods.

## Found along the way

- Two games run side by side on one PC without trouble, and neither pauses when its window is not in front.
- The second game on a PC can't start Steam: steamworks4j unpacks `steam_api64.dll` to one shared temp
  folder and the first game holds it open. Steam P2P will need two PCs (and two Steam accounts) to test.
- A generated dungeon level is about 2 MB as sent; the camp is under 1 MB.
