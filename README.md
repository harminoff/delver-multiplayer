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
- The host's monsters go for whichever player is nearer. What they do to the joiner is sent to the joiner's
  game, which works out the damage with that player's own armour and luck. The joiner's own monsters are
  held still.

## What it does not do yet

- The joiner can't see the host's monsters, or hit them: only the host's game runs them, and nothing about
  them is sent yet. Being hit by something invisible is where this stands.
- Doors, loot and traps still run separately in each game.
- On the host, monsters walk into the joiner rather than stopping at them, and arrows and spells aimed at
  the joiner pass through (read from the code, not tested). The host gets the credit for every kill.
- A joiner who runs out of health gets the game's ordinary game over.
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
saves pictures; the options are listed at the top of that file. Test games run from a separate copy of the
game in `test\game` (not committed), so the real saves and mods are never touched:

    .\tools\make-test-copy.ps1          makes the copy, or refreshes the mod in it after a change

    tools/run-pair.sh [--fresh] "<host options>" "<join options>" [port]

`run-pair.sh` starts a hosting game and, eight seconds later, a joining one, in small windows side by side,
and waits for both to close; give each a `quit=N`. `--fresh` wipes the copy's saves so both start at the
camp. Their output is in `test\host.log` and `test\join.log`, where each game says every two seconds where
its player is and where it shows the other. A port of its own lets several pairs run at once.

    tools/run-pair.sh --fresh "spin,descend=22,quit=60" "apart,walk,quit=50"

The monster test goes down to the first dungeon level, stands both players in a flat stretch of it and puts
a skeleton three tiles past the joiner:

    tools/run-pair.sh --fresh "tough,dungeon,arena,monster,quit=85" "arena,tough,quit=75"

Don't rebuild the mod into the test copy while a test game is running: the game loads classes as it needs
them, and one swapped underneath it hangs with its window open.

## How the code is laid out

`Main` owns the connection (`Link`), the shared level and the other player's position. Everything else is a
`Feature`: a class of its own that `Main` calls each frame and hands its messages to (`Monsters` is the
first). A new piece of shared play is a new `Feature` on the list in `Main`, with message types from a
range of its own.

## Found along the way

- Two games run side by side on one PC without trouble, and neither pauses when its window is not in front.
- The second game on a PC can't start Steam: steamworks4j unpacks `steam_api64.dll` to one shared temp
  folder and the first game holds it open. Steam P2P will need two PCs (and two Steam accounts) to test.
- A generated dungeon level is about 2 MB as sent; the camp is under 1 MB.
- A new game's first levels are the camp ("Wilderness"), then a small way-in level, then "Dungeon 1".
- Monsters find the player in two places, and both can be swapped for the length of one monster's turn: the
  game's `player` field and the static `Game.pathfinding` (a single map of the way to the player). That is
  how the host's monsters are pointed at the joiner without changing a game class. `Entity.skipTick` keeps
  the game's own loop from running the same monster again.
- Monster test, 2026-12-12: the skeleton was alerted, found a path and walked the three tiles to the joiner,
  not the host; over about 80 seconds the host recorded 139 attacks on the joiner by two monsters, and the
  joiner's health went from 200 to below zero. The host lost 52 health in the same run, most likely to other
  monsters nearer to it (not confirmed which).
