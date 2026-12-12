# Delver Multiplayer

A code mod for [Delver](https://store.steampowered.com/app/249630/Delver/) 1.08 that puts two players in the
same dungeon. The host's game runs the world: its monsters, items, doors and traps are the ones both players
see, fight, pick up and use. The first co-op rules (stairs, downed and revive, shared loot and experience)
are in. Everything so far has been tested with two games on one PC, not yet by two people over a network.
The rules it is being built towards are in [RULES.md](RULES.md).

## What it does

- One game hosts, one joins.
- The host sends the level it is standing in, the same bytes the game writes to a save. The joiner loads
  them in place of its own level and is put where the host stands.
- Each game sends where its player is twenty times a second, and shows the other player as a sprite (the
  thief from the game's own monster sheet).
- The host's game runs the monsters. They go for whichever player is nearer, stop at that player's body,
  and their swings, arrows, spells and explosions hit that player. What reaches the joiner is sent to the
  joiner's game: a swing is rolled against the joiner's own armour, and an arrow, spell or explosion lands
  as the host worked it out.
- The joiner sees the host's monsters: where they are, their sprite frame, new ones as they appear (sent
  whole, as a save would hold them), and gone when they die on the host. The two games number the level's
  monsters the same way and check that they agree after every level change. The joiner's game runs no
  monsters of its own.
- The floor changes only when both players are at the same stairs: press Use on them and stay within a tile
  and a half. Warps between levels wait the same way. The host's game then takes the stairs and the joiner
  comes along.
- A player at zero health is downed, not dead. The other player stands over them and holds Use for 3
  seconds; they get up with a quarter of their health. Monsters leave a downed player alone and go for the
  one still standing. When both are down, the run ends in both games as an ordinary death does.
- The joiner fights the host's monsters with any weapon, bow, wand or thrown item. Hits land on the host's
  real monster with the game's own rules (hurt, knockback, stun, poison, fire, slow, paralysis). Health
  stays in step, and a monster that dies dies in both games, leaving its corpse. Every kill gives both
  players the full experience and counts in both players' kill totals. The players cannot hurt each other.
- Both players share one set of items. What one picks up is gone for the other (the host decides who was
  first); what one drops, or a dead monster or broken crate leaves, the other can pick up. Gold is split
  evenly, and the one who picks it up keeps the odd coin.
- The level's doors, buttons, Use triggers, movers (gates, platforms, pressure plates, falling floors),
  spikes and breakables are the host's in both games. The joiner's game runs none of them on its own. A
  joiner's Use on a door or button is done by the host's game with the joiner's keys, and a joiner's hit on
  a crate breaks the host's. The host's plates, touch triggers and spikes react to the joiner.

## What it does not do yet

- Flying arrows, thrown items and lit bombs are not shared until they land (bombs not at all). An arrow the
  joiner shoots that misses is lost when it lands.
- The joiner sees no monster missiles, and no status effects on monsters. Knockback and the push of an
  explosion don't reach the joiner, and a teleport trap moves only the host.
- Sounds of movers and buttons play only on the host. Lights and particle effects that a trigger switches
  are not shown to the joiner.
- The other player has no name, facing or animation. A downed player's own screen shows 1 health and no
  revive progress, and the pause menu doesn't open while down.
- The way out of the dungeon (the exit in Dungeon 1) is not held by the stairs rule, and checks only the
  host for the orb.
- If the connection drops, a downed player gets up, and the joiner's level becomes its own world again.
- There is no co-op save yet: each player uses an ordinary save slot, and the joiner's slot is overwritten
  with the host's levels.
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

Each feature's own test options are listed at the top of its test class:

| Class | Options | Example |
|-------|---------|---------|
| `MirrorTest` | host `lure=S`, `kill=S`, `onward=S`; joiner `drop=N`, `stray`, `face` | `"tough,dungeon,arena,monster,lure=4,kill=40,onward=55,quit=110" "arena,tough,face,quit=100"` |
| `HazardTest` | host `clear`, `spawn=NAME`, `spawnby=me`, `root`, `blast=N`; joiner `beside=D` | `"tough,dungeon,arena,clear,spawn=ARCHER,root,quit=85" "arena,tough,quit=75"` |
| `CoopTest` | `stairs=T[:T]`, `upstairs=T[:T]`, `warp=T`, `firewarp=T`, `down=T`, `revive=T`, `coop` | `"tough,dungeon,stairs=20:50,down=22,quit=95" "tough,stairs=25,revive=35,quit=88"` |
| `FightTest` | `arm=ITEM`, `fight=T`, `toss=T`, `aim=player`, `reach`, `fightfor=S`, `away=T` | `"tough,dungeon,arena,clear,spawn=SKELETON,quit=80" "arena,tough,arm=Iron sword,fight=6,reach,quit=70"` |
| `LootTest` | `loot` (a scripted run of pickups, drops, races and a level change, in both games) | `"tough,dungeon,arena,clear,loot,quit=185" "arena,tough,loot,quit=175"` |
| `FixturesTest` | `opendoor=T`, `watchdoor=T`, `gate`, `lock`, `key=T`, `press=T`, `smash=T`, `plate=T` | `"tough,dungeon,arena,clear,opendoor=6,gate,lock,press=24,smash=30,onward=60,quit=95" "arena,tough,watchdoor=3,opendoor=12:21,key=16,press=17,smash=38,plate=46,quit=90"` |

The joiner's log has a "mirror check" line comparing where it draws each monster with where the host has
it.

Don't rebuild the mod into the test copy while a test game is running: the game loads classes as it needs
them, and one swapped underneath it hangs with its window open.

## How the code is laid out

`Main` owns the connection (`Link`), the shared level and the other player's position. Everything else is a
`Feature`: a class of its own that `Main` calls each frame and hands its messages to. A new piece of shared
play is a new `Feature` on the list in `Main`, with message types from a range of its own.

| Feature | Does |
|---------|------|
| `Monsters` (with `RemotePlayer`, `Paths`, `JoinerHash`) | host: monsters and what they shoot deal with both players |
| `Mirror` (with `Fight`) | joiner: shows the host's monsters, and sends the host what the joiner does to them; kills and experience |
| `Loot` | the items lying in the level are the host's: pickups, drops, gold |
| `Fixtures` | doors, buttons, triggers, movers, spikes and breakables are the host's |
| `PartyStairs` | the stairs rule |
| `Downed` | downed and revive; last on the list, so it sees a fall to zero health before the game does |

Shared helpers: `Use` (the player's Use press, seen and taken before the game acts on it), `Ids` (numbers
both games know a level's entities by) and `EntityBytes` (one entity as the game would save it).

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
- Everything in the game that asks "what is near here" asks the level's spatial hash, a public field. A
  hash of the mod's own that can also find the joiner's stand-in is how monsters stop at the joiner and
  their arrows and explosions hit them. The game shifts a player's box by half a tile for arrows only.
- The game's Kryo can send a single entity with `writeClassAndObject`; a monster is about 5 KB.
- Some levels spawn the same monsters in both games on their own (10 zombies in a Dungeon 2); the joiner
  takes its own away and receives the host's.
- The game kills its player at the start of its tick and ends the run only when the dying animation stops.
  Setting `isDead` with an animation that never ends is how a player is downed without the run ending.
- Stairs are taken by a Use press on them; the press can be taken out of the game's input before the game
  sees it. Warps (`TriggeredWarp`) are in normal play: the camp's waterfall cave, its way into the intro
  level, and the Well's pit.
- Standing in the middle of a tile with an angled wall can put a player behind the wall, where no monster
  sees them. The test helper once stood the joiner on one and no monster attacked for a whole run.
- Tests of the combined mod, 2026-12-12, each a pair of games on one PC:
  - A skeleton stopped half a tile from the joiner (boxes touching); 39 swings sent, 39 received. The
    joiner's copies were drawn within 0.11 tiles of the host's monsters, and the two games agreed on every
    monster after every level transfer (26 of 26 then 25 of 25 in one run, 27 of 27 then 23 of 23 in
    another).
  - A rooted archer: 21 of 21 arrows and 7 of 7 test explosions reached the joiner; the host, two tiles
    away, lost nothing.
  - A joiner downed by the skeleton stayed down unharmed while the skeleton turned on the host; the host
    revived them in 3.02 seconds; when both were down the run ended in both games.
  - With one player down the stairs stayed shut; after the revive both went down a floor together.
  - Earlier, before monsters were sent to the joiner: the host lost 52 health in a run where a skeleton
    attacked the joiner. Traced hit by hit, all of it came from monsters attacking the host itself.
- The joiner's copies of the host's monsters never run, so anything that changes one was done by the
  joiner's own game. Comparing each copy with what the host last said is how the joiner's hits are found,
  whatever the weapon, without touching the game's attack code.
- A potion a player throws becomes a `Bomb`; treating every bomb as a hazard to both players let the host's
  potions hurt the joiner. Only a monster's potion counts now.
- An item set to be picked up by walking into it is taken by the player's collision even when the item
  never runs. That once put the same item in the joiner's pack twice; the flag is now off on the joiner's
  copies and the host is asked instead.
- Generated dungeon pieces hold, in all: 1021 breakables, 403 movers, 126 triggers, 85 spikes, 61 doors and
  17 buttons. No generated door is locked; only hand-made levels have locked doors.
- Tests of the second wave on the combined mod, 2026-12-12, each a pair of games on one PC:
  - The joiner killed a skeleton with a sword (12 to 5 to 0 on the host) and with a bow (five hits); both
    players' experience went from 0 to 4 and both counted the kill. The five arrows went into the host's
    monster, dropped as a stack when it died, and appeared in the joiner's game.
  - Loot: 85 of 85 items matched after the transfer and 58 of 58 after the stairs; 15 items given to the
    joiner; in eight races for one item exactly one player got it each time; gold ended 48 and 48 from 40
    each; an item dropped just before a level change came back to its owner.
  - Fixtures: 135 of 135 matched; a door the host opened opened for the joiner; the joiner's Use on a locked
    door got "LOCKED", and with a key opened it and took the key; a button either player pressed moved a
    gate in both games; a crate broken by each player broke for the other; 118 of 118 after the stairs.
  - Downed, revive and the stairs rule still worked with all of this in place.
  - From the agents' own runs, not repeated on the combined mod: wands (including paralyse and ice), a
    thrown dagger, the host's kills crediting the joiner, a kill with the host far away, and players
    attacking each other with every kind of weapon for no damage.
- Not tested: picking up by mouse click; drops other than the Drop key; spikes and falling floors against
  the joiner; the party going through a warp together; disconnects; two PCs with real network delay; and
  how a downed player looks in the other game.
