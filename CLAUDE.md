# Delver Multiplayer

A code mod that adds co-op to **Delver 1.08** (Java 8, libGDX, Steam app 249630): several people in the
same dungeon, in the same run (as many as the host chooses: up to eight from 0.4.0, no limit of the mod's own from 0.7.0). This file is the orientation for a new session. The depth is in
[README.md](README.md) (what is built, how the code is laid out, what was found along the way),
[RULES.md](RULES.md) (how a co-op run plays, and which rules are decided) and [CHANGELOG.md](CHANGELOG.md).
Read the README section you need before changing that part; do not re-research what it already records.

## Where it stands (2026-12-29)

- **Released: 0.7.0** (2026-12-29, uploaded when the owner asked; the commit headed "Release 0.7.0"; protocol 7). Called 0.6.3 while it was built. Uploaded a second time that day without the limit of eight players (the owner asked; the commit headed "0.7.0 again"): `Session.MAX_PLAYERS` is 250, what a Steam lobby holds. `Meter` (the log's `measure:` lines; `Link.PING`/`PONG`,
  10 and 11), `Squeezer` (a message compressed once for all guests), `Updates` (each guest is sent what is near
  them; `Mirror`, `Fixtures` and `Loot` tell it their things), `Sight` (how near each guest is to a place: `Updates`, the other
  guests' positions and `Flight` go by it), `Shorthand` (how monsters, fixtures, items and
  players stand, only what changed since that guest was last told; players in one message, `Link.PLACES`, 12), `Paths` (one map of ways for all players, each with only their own steps) and `Readout` ("Show ping while playing"). `MazeTest` puts up to eight games in a big maze, or each on a floor of
  its own in a Custom Game level (`mazewalk=floor:K`: a flat level hides what stacked floors cost), `lag=MS` on the
  stand-in delays what comes. `tools/run-crowd.sh` (2026-12-29) puts up to 249 pretend players (`tools/crowd`, one program, no
  games, not in the package) on one test host. On a quiet PC 32 players hold 60 frames in a flat
  and in a layered maze, and 64 do in the flat one; 64 in the layered one take 67 to 75% of the host's thread and
  mostly hold it. For more, what comes next: what is in flight (after the monsters now the most of what is sent in a level of floors), the host's own work for each monster and
  player (`Monsters`, `Sight` in a level of floors), movement that may be lost (Steam's unreliable sends; a new protocol). README "What a run costs" has the numbers.
- **0.6.2 (2026-12-26, uploaded that day)**: players set up with **Harminoff's Mod Loader**, a Workshop item of its own
  (repository `C:\Programming\Repos\Delver Mod Loader`; its `PLAN.md` is the plan all our mods follow), with no launch
  line. The old line and `setup\DelverMultiplayerSetup.jar` go on working and must stay for good. The loader's item id is
  only in `workshop\loader-id.txt` (`{LOADER_ID}` in the texts); nothing uploads while that is empty. The Multiplayer
  window works with a controller (tried with made-up presses, `pad` steps; not with a real one). Steam Deck through Proton
  is what it is made for but nobody has tried it. Still protocol 6. 0.6.1 (2026-12-18) moved the pause menu's button.
- **0.6.0** (2026-12-17, uploaded when the owner asked: the dropped orb, and Custom Game's levels of floors; the commit headed "Release 0.6.0"). Before it 0.5.3 (2026-12-16, uploaded when the owner asked; 0.5.0, 0.5.1 and 0.5.2 went up on 2026-12-14), on the Steam Workshop as item **3855135530**, which is **public** (the
  owner asked for that on 2026-12-13). 0.3.5 was uploaded from commit `f0803a7`; 0.4.0 and 0.5.0 are the
  commits headed "Release 0.4.0" and "Release 0.5.0", and 0.5.1 is `accaceb` ("Release 0.5.1: ..."). The GitHub remote `origin` is private;
  this file is on `master` (before 2026-12-13 it lived only on a local `claude-md` branch, now behind).
- **0.4.0: up to eight players, as many as the host chooses (four until it does)**, with monsters tougher
  for the number of players. Merged in pull request 10 (merge commit `8e09e6b`), uploaded on 2026-12-13 when
  the owner asked. Protocol 5: a 0.3.x game and a 0.4 game refuse each other. The plan it was built from is `PLAN-more-players.md`; README "More than two
  players" says what was tested (two to four games on one PC by address, the party size with up to eight)
  and what was not (anything over Steam with more than one joiner). The Workshop text and pictures show
  eight players (how they were taken: `workshop\UPLOAD.md`).
- **0.5.0, the mod check** (2026-12-14, uploaded when the owner asked; built on branch
  `claude/suspicious-edison-23dbab`). Protocol 6: a 0.4
  game and a 0.5 game refuse each other. Everyone in a run must have the same mods that change the game;
  README "Mods" says how they are told apart and what was tested (by address with stand-in mods) and what was
  not (the Workshop page in Steam's overlay, the lobby's list of mods between two Steam accounts). The mod
  never subscribes to a Workshop item itself: an id from another game could name anything (rule 9's spirit).
- **0.5.1** (2026-12-14, uploaded when the owner asked, with its change notes, the page text and the same
  six screenshots; the page's pictures do not yet show the map marks or quick messages). Fixes from the first two-PC game: a joiner's Use key now reaches the mod
  (doors, buttons, levers, Use pickups, stairs), joiners hear the host's monsters (`Voices`, Link 26) and the
  level's music. Still protocol 6: it plays with 0.5.0, but each fix needs 0.5.1 in the game named in
  CHANGELOG.md. Tested with two games on one PC; not yet between two PCs.
- **Added to 0.5.1 on 2026-12-14, from what the two players reported after that game** (branch
  `found-in-play`, four agents' work merged; see CHANGELOG.md): the other players on both maps (`MapMarks`,
  no messages); quick messages, T then a number (`QuickMessages`, Link 32 and 33, a number and never text);
  the stairs rule in the camp, where a Use lands on the button that opens the stairs and took the host down
  alone (`PartyStairs.opens`), a gamepad's Use held like the key's, and a backstop at the game's level change
  screen (`StairsGate`); Escape, which the game's own check closed again a frame after it opened the pause
  menu (`Menus.escapeCheck`), and which now goes back a page in the Multiplayer window. Tested with two to
  five games on one PC by address; not between two PCs, not over Steam, not with a real gamepad. Left for the
  owner: typed chat (advice: only together with a per-player mute and a host "chat off"), name tags in the
  map colours, whether out players show on the map, Escape for a knocked-down player.
- **No backwards compatibility** (the owner's decision, 2026-12-29): `Session.PROTOCOL` is 7 from 0.7.0 (6 from 0.5.0 to 0.6.2), games that
  differ in it refuse each other, and nothing in the mod understands an older version's messages. A change to what is said raises the
  number once per release; do not add fallbacks, optional fields or tests for older versions. What stays is not that: runs saved by older
  versions, and the old launch line with `setup\` (below).
- From 0.6.0: Custom Game's levels of floors (`Floors.java`, README "Custom Game's
  levels of floors"; `Link.FLOORS`, 9). Tried from Custom
  Game's repository with its `tools\coop-pair.ps1`.
- Built and tested with two games on one PC: shared level, monsters, loot, doors and traps, stairs
  together, the way out of the dungeon and the win, knock-down and revive, a co-op save of its own, things
  in flight (arrows, spells, bombs, explosions), what the host's world does to the joiner (knockback,
  pushes, status effects, teleport traps), monsters' status looks, the level's sounds and linked lights,
  menus that don't stop the world while connected, the waiting room, Steam lobbies and invites, public
  games, safe loading of what the other game sends, the Multiplayer menu, figure choice, name tags,
  monsters' back views.
- **Two PCs: played once** (2026-12-14, on 0.5.0). A stranger found the owner's public run in the public
  list and joined over Steam (two players): the lobby, the P2P connection, the mod check, the waiting room,
  the level, monsters, loot, gold, breakables, fights, knock-down and the run's end all worked, by the host's
  log (`multiplayer-log.txt` in the real game's folder; read it, never write it). What failed: every Use key
  press of the joiner (doors shut again on them), monster sounds and music on the joiner (fixed in 0.5.1).
  Still never played: an invite sent and accepted, a friend joining from the friends list, more than one
  joiner over Steam, the joiner's own log. One Steam account cannot be both players, so on this PC a
  Steam-on pair gets as far as the lobby and the lists, and then the connection breaks.
- **0.5.3** (2026-12-16, the commit headed "Release 0.5.3"): what the owner's friends reported after playing. Gold is
  its finder's and can be given; repeating sounds, egg webs, fire, the Pit's pillar and corpses are the same in every
  game; bombs and thrown potions hurt players; the door out of the dungeon and the ending work for guests; an out
  player's view is steady, hears the party and switches with attack. Still protocol 6. Tested with two to four games
  on one PC; not between two PCs, not over Steam, not with a real gamepad.
- **0.5.2** (2026-12-14, the commit headed "Release 0.5.2"): the black and magenta screen. A
  friend, and then the owner, saw the level behind the main menu and every level drawn flat black and
  magenta with this mod on and Delver HD off. Cause: Delver HD's setup writes its screen filter into the
  game's `options.txt`; without Delver HD the game draws through a magenta stand-in shader (its own
  behaviour). `LostFilter` drops a filter whose files are missing, in memory only, at the start. The
  mod's own launch line has now been used on the owner's real game (`multiplayer-setup-log.txt` is there).
- Current limits, in full: "What it does not do yet" in the README. The main ones: co-op only, no other way of playing yet; players hurt each other only with bombs and
  thrown potions (0.5.3);
  the whole party is always in one level; Windows, and Steam Deck through Proton untried; no classes; only monsters' health (and their
  experience) is tuned for the number of players, by a first guess (0.4.0; nothing in 0.3.5); the run lives on the host's PC and ends for all when the host leaves; an item can exist twice after a host crash; a partner can still crash
  your game (memory) or cheat with their own character and drops; public games have no block list or chat,
  and the list shows six runs with no paging.

### What is left, in the order last agreed (2026-12-13)

1. More two-PC play (a first game with a stranger was played on 2026-12-14; see above), and releasing 0.5.1.
2. Duplicated items after a host crash.
3. Difficulty for the number of players: built for 0.4.0 (2026-12-13), not released. Monsters' health x(1 + 0.5 per extra player), given once by the host's game and kept, experience
   by the same factor, damage and numbers unchanged (`Toughness`; RULES.md "Difficulty"). Tested with one, two
   and four games on one PC; the 0.5 still needs tuning by play.
4. Downed rough edges (a down player's screen shows 1 health, no pause menu while down, an out player still
   holds a plate down, and hears running water from where they fell).
5. Partner visuals (the partner is a monster figure, whatever they carry).
6. More than two players: released as 0.4.0, up to eight at the host's choice (above); not played by
   people.
7. Removing the F keys.
8. Game modes and more host settings: reviewed on 2026-12-13, nothing built, nothing chosen (see "Open
   questions").

Possible follow-ups to public games, not asked for yet: a block list, paging on the public list, chat.

## Rules that must hold

1. **No game class is changed or replaced.** The mod works through public fields, reflection and
   subclasses of the game's own classes. Anything the mod adds to a level is a base-game class and is never
   saved or sent with the level.
2. **No game code in the repository.** The decompiled source is read-only reference outside it (below).
   Never copy from it, never commit anything from a `reference` folder.
3. **No new game art in the repository** beyond what is there: the seven monster back sheets in
   `mod\DelverMultiplayer\backs`, `workshop\modPreview.png` and `workshop\screenshots`. Extracted game data
   and trial output stay outside the repository or in the git-ignored `test\` folder.
4. **The owner's real game is never touched by a test.** Tests run only from the isolated copy in
   `test\game`. Scripts read `delver.jar` and the Java runtime from the Steam install and write nothing
   there. The three single-player save slots are never read, written or deleted by the mod, and
   `tools/decoys.sh check` proves it after a test.
5. **The GitHub repository stays private.** It holds art derived from the game's and pictures of the game.
6. **Privacy.** The owner's Steam name and SteamID go nowhere: not into the README, commits, Workshop text,
   screenshots or any outside request. Mask them in command output
   (`sed -E 's/7656[0-9]{13}/<steamid>/g'`). Pictures and logs that show them stay in `test\` (a Steam-on
   picture of the friends or public list shows the real name). Screenshots for the Workshop are taken with
   Steam off and invented names (Ava and Ben). A test game writes "Ava" into its lobby, never the Steam name.
7. **Ask before each push to GitHub and each Workshop upload**, unless the request in front of you already
   says to. A past yes does not cover the next one. Committing to local `master` is fine when the task
   covers it.
8. **Downloads, accounts, keys and passwords are the owner's.** Ask before any download, saying what, from
   where and how big. GitHub goes through the already signed-in `gh` CLI.
9. Do not look for ways to run code from a data-only Workshop mod (deserialization tricks and the like).
   Code runs through the code mod loader, which the player installs knowingly.
10. **Bytes from the other game are read only through `SafeLoad`.** Never hand them to the game's own
    loaders directly (`KryoSerializer.loadLevel` falls back to an old, ungated reader; `JsonUtil.fromJson`
    builds any class). Levels go through `SafeLoad.level`, entities through `EntityBytes.read`, characters
    through `Characters.read`, and anything written into a save the game will read later is checked first.
    A new message type checks its own length (reading past its end throws); `Main` drops a message that throws.

## Layout

| Path | What |
|------|------|
| `mod\DelverMultiplayer\src\delvermp\` | The mod: about 29,000 lines of Java in one package (64 files) |
| `mod\DelverMultiplayer\java\main.txt` | Names `delvermp.Main`, which the code mod loader starts. Compiled classes land beside it (git-ignored) |
| `mod\DelverMultiplayer\backs\` | Shipped back-view sheets for the game's monsters, and `backs.txt` |
| `setup\` | `DelverMultiplayerSetup.jar`: what the Steam launch line of a player from before 0.6.2 runs. Puts the older code mod loader into `delver.jar` unless Harminoff's Mod Loader is in, then starts the game. It must stay in the item, at the same place |
| `tools\` | Build, test and release scripts (below) |
| `workshop\` | The Workshop page: `description.txt` (BBCode, under 8000 bytes), `changenotes.txt`, `README.txt` (goes in the package), `modPreview.png`, `screenshots\` (six, in name order), `loader-id.txt` (the loader's Workshop id), and `UPLOAD.md` (the release procedure) |
| `test\`, `dist\` | Git-ignored: the test copy of the game with its logs and pictures; the built Workshop folder |

Outside the repository, on the owner's PC:

- `C:\Programming\Repos\Doom Delver\reference\`: `delver-decompiled\com\interrupt\...` (decompiled 1.08,
  the source of truth for how the game works), `base-game\` (its assets) and `delverengine\`. Read-only.
- `C:\Programming\Repos\Delver Texture Mods\`: the owner's other repository, home of the code mod loader
  (`tools\modloader\src`) and of Delver HD (Workshop item 3848328436), the loader's first user. Do not
  change that repository.
- `C:\Program Files (x86)\Steam\steamapps\common\Delver`: the real game. Its untouched jar is kept as
  `delver.jar.original`.

## How the mod works, in one page

Delver loads only data, art and shaders from mods. The **code mod loader** is two small classes added to
`delver.jar`, or since 0.6.2 a jar beside it that `delver.l4j.ini` starts as a Java agent; it loads the `java` folder of every enabled mod and starts the classes in `java\main.txt`.
It runs on the game's bundled Java 8, so the mod is compiled with `--release 8`.

- **The host's game runs the world.** The joiner plays in a copy of the host's level, shows what the host
  says, and sends the host what its player does (a hit, a Use, a pickup, a drop).
- `Main` owns the connection (`Link`), the shared level and the other player's position, and calls every
  feature each frame. `Link` is a `SocketLink` (address and port, default 47800) or a `PacketLink` over a
  `Carrier`: `SteamCarrier` (Steam P2P) or `StandInCarrier` (tests). Each message is handled on its own:
  one that can't be read is dropped and logged, and 50 in a minute close the connection.
- `Session` owns the run: who hosts, who may join, which save each game plays, each joiner's character, and
  the waiting room (states `ROOM` for the host, `IN_ROOM` for the joiner). `CoopSave`, `SaveGuard`,
  `Characters` and `Identity` are its helpers. The co-op run is save slot 20 on the host's PC, apart from
  the three single-player slots.
- Everything else is a `Feature`, on the list in `Main`: `Menus` (first), `Monsters`, `Mirror` (with
  `Fight` and `Ailments`), `Flight`, `Loot`, `Fixtures`, `Echoes`, `PartyStairs`, `MapMarks`, `QuickMessages`,
  `Downed`, `Backs`, and in
  `Main` each other player's `Figure` and `NameTag` (kept in their `Peer`). `Toughness` (0.4.0, not a
  `Feature`: `Main` calls it every frame the host plays the run, joined or not) makes monsters tougher for the
  number of players and marks each in its unused `Actor.exp` so it is done once. A new piece of shared play is a new `Feature` on that
  list with message types from a range of its own (`Link`).
- `Steam` holds the lobby (room for 250, marked full by its data at the host's party size; `open` and `stage` for public games),
  the friends and public lists, invites and who is let in: a friend in the lobby, or any member when the
  host chose Public.
- `SafeLoad` is the gate on every class named in what the other game sends (rule 10).
- `Mods` (0.5.0) is the mod check. It looks at every mod folder (again when its files change): a mod
  "changes the game" if it has code (`java\main.txt`, `.class`, `.jar`) or play data (`data` files other than
  art definitions, `generator`, `levels`, `maps`, stray `.dat`/`.bin`/`.json`); Delver HD and this mod never
  count. Each counted mod is its Workshop id (or `local:`
  and its folder name), a 12-letter hash of the files that count, and a cleaned name; never a path. The
  joiner sends its list at the end of HELLO, the host answers with `Link.MODS` before ACCEPT/REFUSE and
  refuses a list that is not the same. `Mods.setOn` switches a mod through the game's `ModManager` and
  `save/modslist.dat`; what needs a restart is judged against a snapshot taken at the start
  (`Mods.waitingForRestart`), and nothing hosts or joins until then, nor with more than 64 (`Mods.whyNotNow`).
  A guest's room messages carry its list again; the host rechecks at Start and the guest on WELCOME. While a
  run is played here the game's `ModManager.refresh()` is never called (`Mods.live`). The run's mods are
  `save\20\delvermp\mods.txt` (`CoopSave`). `Steam` puts the host's list in its lobby (`mods`, `modlist`).
- `Menu` adds a Multiplayer button to the game's main menu and pause menu and shows a window built on the
  game's own `WindowOverlay`: the main page, the friends list, Find a public game, the waiting room, the
  invite list, Your player and Mods (tick boxes on the host's side, the host's list against yours after a
  refusal). `Settings` is the player's `multiplayer-settings.txt` (figure, name tags,
  public, the last address). The keys F7, F9, F10 and F11 still do what the menu does, and the tests press
  them.
- From 0.4.0 there is no single "other player": `Main` keeps a list of `Peer`s (`main.peers()`), each
  with a slot number (host 0). Every joiner talks only to the host, which passes on what a joiner's game
  says about its own player (`Link.relayed`, `Link.FROM`/`TO`). `Session.MAX_PLAYERS` (250) is a Steam lobby's room, not a
  limit of the mod's; `Session.partySize()` is the one answer to how many players a host's room and run take (the
  host's `players` setting, default 4; the test option `party=N` wins over it). A `Feature` is told who sent a message and who joined or left; keep per-player
  state in a map keyed by the `Peer` and clear it in `left(peer)`.

The README's "How the code is laid out" has the table of features and the reasoning; "Found along the way"
records how the game behaves where it was not obvious (how monsters are pointed at the joiner, how a
player is knocked down without the run ending, how the game's Kryo finds classes, and so on).

## Build, test, release

Always start from the repository root; the shell's working directory has drifted into `src` before. Check
that no test game is still running before rebuilding (`tasklist | grep -i java.exe`), and stop only games
you started.

```
powershell -NoProfile -ExecutionPolicy Bypass -File tools/make-test-copy.ps1    # build, install into test\game
tools/run-pair.sh [--fresh | --fresh-coop | --solo | --steam | --rejoin N "opts"] "<host options>" "<join options>" [port]
tools/run-party.sh [--fresh | --fresh-coop] "<host options>" "<join 1 options>" ["<join 2 options>" ...] [port]   # a host and N joiners
tools/run-crowd.sh [--fresh-coop] N "<host options>" ["<crowd options>"] [port]   # a host and N pretend players (no games)
tools/run-test.sh NAME "<options>" [port]                                      # one game; log in test/NAME.log
tools/decoys.sh check                                                          # must say: decoys: unchanged (9 files)
powershell -NoProfile -ExecutionPolicy Bypass -File tools/package-workshop.ps1  # checks, builds dist\
powershell -NoProfile -ExecutionPolicy Bypass -File tools/upload-workshop.ps1 -Plan    # what would go; asks Steam nothing
powershell -NoProfile -ExecutionPolicy Bypass -File tools/upload-workshop.ps1 -Check   # asks Steam, uploads nothing
```

- A test game is driven by the `DELVERMP_TEST` options, listed at the top of `Dev.java`. `run-pair.sh`
  starts a host and, eight seconds later, a joiner, and waits for both; give each a `quit=N`. Logs are
  `test/host.log` and `test/join.log`. Pass a port of your own so pairs do not collide. Flags combine
  (`--steam --fresh-coop`).
- The regressions worth running after a change to shared play, with their option strings in the README's
  test table: stairs and revive (`--fresh-coop "tough,dungeon,stairs=20:50,down=22,quit=95"
  "tough,stairs=25,revive=35,quit=88"`), the fight test, the loot test, and the waiting room by menu.
  `gatecheck` (with `--solo`) checks the loading gate; `garbage=T:N` sends broken messages.
- The menu is driven by `menu=T:STEP+T:STEP...` (`MenuTest.java`): `mainmenu`, `open`, `pause`,
  `address TEXT`, `name TEXT`, `shot NAME` (saved to `test/menu/NAME.png`), or a button's or tick box's
  text (`Host a co-op run`, `Ready`, `Public`, `Find a public game`, ...). Run menu tests at
  `size=1280:720` for pictures; the default small window is too small for the window in a game.
- A passing run means: the expected lines in both logs, zero lines containing `Exception` (or only the ones
  a test causes on purpose, which it logs), and decoys unchanged. Look at the pictures yourself before
  saying something looks right.
- **Steam-on runs** only through `run-pair.sh --steam`, short and few. They use the owner's real Steam
  account: players only stand still (a game given an option outside `Dev.STEAM_SAFE` closes at once), no
  invite or message is ever sent to anyone (`Steam.invite` refuses in a test game), and Steam's settings
  and friends are left alone. Test lobbies are Private unless `lobby=public`; `steamself` lets a game list
  its own account's lobby.
- **A release**: the version is the first `## ` heading of `CHANGELOG.md`. When behaviour changes, update
  together `README.md`, `CHANGELOG.md`, `workshop\changenotes.txt`, `workshop\README.txt` and
  `workshop\description.txt`, and retake a Workshop picture that no longer shows the menu as it is. Commit,
  then follow `workshop\UPLOAD.md`. `upload-workshop.ps1` rebuilds the package, posts the change notes and
  description, and replaces the page's screenshots with `workshop\screenshots`. Without `-Visibility` the
  item's visibility is left as it is. The uploader needs Java 22 or later; the mod itself must stay Java 8.
  Close every game first. After uploading, `-Check` shows what Steam has.

## Working with the owner

- Report what was tested and what was not, separately and plainly. Most of this project's risk sits in the
  untested two-PC path.
- Larger pieces of work have gone well as a subagent on a stronger-effort model in its own git worktree,
  then reviewed, merged locally and tested again as a whole here. Small work is done directly.
- GitHub flow when asked to publish: a branch, a pull request, merge, then bring local `master` level
  (`git branch -f master origin/master` when `master` is not checked out anywhere). Release docs and
  pictures have gone straight onto `master` before an upload, then pushed when asked.
- Docs in this repository are written in plain words, without jargon; keep to that.
- Commit messages say what changed for the player or the tester, not which lines moved.

## Open questions (do not act on these unasked)

- **A two-PC test with a friend** of Steam joining, invites and public games. Everything about Steam beyond
  the lobby and the lists is unproven until then.
- **Game modes and host settings.** The owner asked on 2026-12-13 what would be possible (a free for all,
  the first X to the stairs going on, play until X players are eliminated) and was given a list; nothing
  was chosen. What the review found, from reading the code:
  - Ready to build on: the waiting room already carries the host's choices to every guest and remembers
    them (party size, Public); the host alone decides when the party takes the stairs (`PartyStairs`, from
    every player's READY); "out" exists (`Downed`: hidden from the others, the view follows someone still
    playing); kills, experience and gold are per player on the host; the host decides every pickup and
    gold split (`Loot`).
  - Missing: players cannot hurt each other except with bombs and thrown potions (0.5.3; a player is drawn in the other games as a non-solid sprite
    that weapons pass through, and `RemotePlayer.hit` drops a hit from a player), so any fighting between
    players means building hit detection, the message to the victim's game, and who checks it. The game
    holds one level at a time and every joiner plays in a copy of the host's, so a player who "does not
    make it" cannot stay on the old floor: they can only be out and watching. The host is always a player.
    Each game is trusted about its own character and hits, which is weak for competing with strangers.
  - The options given, cheapest first: a race (first X to the stairs go on); last one standing against the
    dungeon (no revives); a score run (winner by kills, gold or experience); elimination by floor; then,
    all needing players to hurt each other: free for all, teams, and a battle royale (which also needs a
    larger or custom level, sending each game only what is near it, and a host that need not play).
  - Small host settings on top of what exists: the mode, how many go through the stairs, revive on or off
    and its time, what happens to out players, gold split or finder keeps, joining after the camp.
  - The advice given: the race first, with a scoreboard, since it needs no fighting between players and
    builds the mode choice in the waiting room that later modes would use. To decide before building: what
    "does not make it" means, and whether a mode's run is kept apart from the saved co-op run.
- **Monsters' health in a very big party**: x(1 + 0.5 per extra player) goes on without end (x8.5 with 16, x32.5 with 64). Left as
  it was when the limit of eight went; the owner may want it to level off.
- **Classes** (the game has unused Rogue, Archer and Wizard definitions) as a step after figure choice.
- **Removing the F-keys** now that the menu exists. The tests still press them.
- Local `master` is checked out in the worktree `kind-jennings-5089f7`, so it is brought level there with
  `git merge --ff-only`. The 18 `agent-*` worktrees and their branches were removed on 2026-12-14 (all
  merged into `master`), and so were the merged local branches `coop-lobby`, `joiner-effects`, `menus-run`,
  `party-exit`, `safe-joining` and `claude/kind-jennings-5089f7`. The worktrees and branches of the 0.5.1 work (`found-in-play`, four `agent-*`, `release-0.5.1-texts`,
  `released-0.5.1`) were removed the same day, here and on GitHub, once merged. Still there: `claude/sad-wu-b8bea3`
  (checked out in another session's worktree), `claude-md` (checked out in the main folder, which another
  session uses; its one commit is an old CLAUDE.md that `master` has replaced), those branches on GitHub,
  and image tooling outside the repository.

## Things that cost time once

- A Use in the camp lands on the button beside the stairs down, not on the stairs. Anything about "Use on the
  stairs" has to think of buttons and triggers that open stairs too (`PartyStairs.opens`).
- The way out of most first floors is not stairs but a door in the wall: an `ExitTile` in the level's tiles, not an
  entity. The test helper's `wayout` puts ordinary stairs in, which hid for months that the party rule never saw the
  door. To reach a real one: `portal=2` in both games, `descend=40` on the host, then `upstairs=T` (not `dungeon`,
  whose warp path leads the stairs up back to the camp). Some floors have a button and hidden stairs instead.
- The game's own checks that read `Gdx.input.isKeyPressed` (Escape is one) are not reached by a key put into
  `GameInput`: a test presses those through LWJGL's own buffers (`TestKeys`, MenuTest's `esc` and `key NAME`).
  For a key the game takes through `keyDown`, `Use.keyAsAKey(key, down)` presses it after the mod's frame, and a
  feature that wants to see such a key first is a `Use.KeyCatcher`.
- A new page, button, tick box or field in the Multiplayer window goes into `buttonOrder` (`Menu.Window.add`), or a
  controller cannot reach it. `menu=` steps `pad down`, `pad a`, `pad b` try it.
- A libGDX `Array`'s iterator cannot be nested: a `for (Entity e : entities)` that calls another one over the
  same kind of list throws ("#iterator() cannot be used nested"). Use index loops over a level's entities.
- A new co-op run with `dungeon` can go below the camp before the joiner arrives when the PC is busy (several
  test pairs at once), and the joiner is refused. Run it again.
- An agent's worktree is cut from the main folder's checkout, which is the old `claude-md` branch: an agent
  starts with `git reset --hard master`, builds its own `test\game` there (`make-test-copy.ps1`, then
  `decoys.sh make` and `record`) and uses ports of its own.
- The mod's frame runs before the game takes in that frame's keys, and the game acts on a key and clears it in
  the same frame: a feature never sees a key press from a player. A test that puts a key into
  `game.input.keyEvents` from inside the frame hides that. Press keys in tests with `Use.pressAsAKey` (through
  the game's `keyDown`, after the frame), and think about this for any new key a feature wants to catch.
- A test game sits on the intro screen until told otherwise, and `shot=` only saves pictures in a game.
  For menus use `MenuTest`'s `mainmenu` and `shot` steps. The main menu fades in over about ten seconds,
  and the Multiplayer window fades in after `open` or `Back`: wait about three seconds before a `shot`.
- With a saved co-op run the host's button reads "Continue the co-op run", not "Host a co-op run": use
  `--fresh-coop` when a menu test presses Host.
- The test copy keeps its settings between runs (`test\game\multiplayer-settings.txt` and
  `multiplayer-settings-join.txt`): a ticked Public, a party size (`players`, which More and Fewer write), a
  figure or the last address carries into the next run and into pictures. Reset what a test changed.
- A new co-op run begins in the wilderness, whose ground is a model over the level's tiles: `spot=` there
  finds no open tile and stands the player at the host's height. Before 2026-12-13 it left every test joiner
  on the host's tile. `run-party.sh` names its games Ava, Ben, Cy... (kept in their identity files).
- A loop that reads `guest.link` after a call that may end the guest crashed the host once; check for the
  guest being gone after anything that can remove it.
- The game's font draws `<` and `>` as icons. The game's skin has no text field style; `Menu` builds one.
- The game's Steam library (steamworks4j 1.6.0) is old. It cannot add screenshots to a Workshop item, so
  the uploader calls `steam_api64.dll` directly for that one call. It has no overlay invite dialog either;
  the waiting room's invite list uses `inviteUserToLobby`.
- A second game on the PC cannot start Steam from the same temp folder; `run-test.sh` gives each game its
  own.
- Steam shows a Workshop description of at most 8000 bytes, not counting `;;` lines; `description.txt` is at
  about 7950. Anything added there means trimming something else.
- The test copy's `options.txt` has no post-processing; a player's real game usually has it on. A fault that
  only shows with `enablePostProcessing` (the black and magenta screen, 0.5.2) was reproduced only after
  copying the graphics lines of the real `options.txt` into `test\game\save\options.txt`. When a player
  reports something drawn wrong, compare the options first.
- The game never says a shader is missing: it hands back a stand-in that paints magenta. Check for the
  shader's files (`ModManager.findFile`), not for a null.
- Right after a visibility change, the Workshop page can show "hidden" to a signed-out visitor for a
  minute. Check again before concluding anything.
- Test joiners that `arena` puts in a level can land on the same tile (joiners 2 and 3 did): a test that
  needs a monster "nearest to player 3" then never places it and says nothing. Move one with `hop=T:DX:DY`.
- A new player can join only at the camp. A party test that goes below it with `--fresh-coop` loses its
  later joiners ("gone below the camp"): first run a short party at the camp to make them members, keep a
  copy of `test\game\save\2*`, and start each test from that copy.
- `spawn=SKELETON` (HazardTest) puts nothing, and says nothing, when no tile two or three from the joiner is
  flat, free, nearer them than anyone else and in sight of them: it depends on where `arena` stood everyone in
  that level. Twice in a row on one saved Dungeon 1. Start again with `--fresh-coop` (a new level) and check
  for "test: put" before reading anything else; `monster` (Dev) failed the same way there.
- The "???" level a new run passes through has no stairs down: CoopTest's `stairs=` there only logs "no stairs
  down in ???". Use Dev's `descend=N` (a level change after N seconds of play) or `dungeon` to get below it.
- A host alone leaves monsters as the game made them (`Toughness` marks nothing); they get the factor in the
  frame the first joiner comes in. A test that wants the factor of three or more players needs a level the
  host enters after everyone is in (a descent, the stairs) or the waiting room's Start.
- The game's font draws no `;` (nothing at all, not a question mark): text shown in the game uses full
  stops and colons. Some older messages still have semicolons and lose them.
- Every test game shares `test\game\mods`, so the two games of a pair have the same mods. To give them
  different ones, `tools/stand-in-mods.sh make` and the options `modsoff=` and `modsgone=` (in memory only).
  A switch made by a menu test (`Switch on N`, a tick box) is written to `test\game\save\modslist.dat`, which
  the copy did not have before: delete it after the test (`stand-in-mods.sh remove` takes the stand-ins'
  lines out).
