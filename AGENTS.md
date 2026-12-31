# Delver Multiplayer: notes for whoever works on it

A code mod that adds co-op to **Delver 1.08** (Java 8, libGDX, Steam app 249630): several people in the same dungeon, in the same run.
Workshop item 3855135530, public.

Read `README.md` first. Then, before changing a part, search these; do not re-research what they already record:

| | |
|---|---|
| `docs/HOW-IT-WORKS.md` | What is built, how the code is laid out, what was found along the way |
| `docs/RULES.md` | How a co-op run plays, and which rules are decided |
| `docs/STATUS.md` | What is released, tested and not tested, what is left, open questions |
| `docs/LESSONS.md` | How the game and the tests behave where it is not obvious |

**No backwards compatibility.** Games whose `Session.PROTOCOL` differs refuse each other. A change to what is said raises the number once per
release; add no fallbacks for older versions. Runs saved by older versions, and the old launch line with `setup\`, must go on working.

In these docs, "the owner" is the maintainer of this repository.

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
5. **Anyone may read this repository.** Commit nothing you would not put on a public page.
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

Outside the repository. The sister repositories are looked for beside this one (`tools\find-repo.ps1`); don't change them from here:

- `doom-delver`: its `tools\setup-reference.ps1` makes `reference\` on your own PC: `delver-decompiled\com\interrupt\...` (decompiled 1.08,
  the source of truth for how the game works), `base-game\` (its assets) and `delverengine\`. Read-only.
- `delver-texture-mods`: Delver HD (Workshop item 3848328436) and the older code mod loader (`tools\modloader\src`).
- `delver-mod-loader`: the loader players have now. Its `docs\DESIGN.md` has the rules all six repositories share.
- `C:\Program Files (x86)\Steam\steamapps\common\Delver`: the real game. Where an older loader is in, its untouched jar is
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

`docs/HOW-IT-WORKS.md`, "How the code is laid out", has the table of features and the reasoning; "Found along the way"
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
- The regressions worth running after a change to shared play, with their option strings in the
  test table of `docs/HOW-IT-WORKS.md`: stairs and revive (`--fresh-coop "tough,dungeon,stairs=20:50,down=22,quit=95"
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
  together `README.md`, `docs\HOW-IT-WORKS.md`, `CHANGELOG.md`, `workshop\changenotes.txt`, `workshop\README.txt` and
  `workshop\description.txt`, and retake a Workshop picture that no longer shows the menu as it is. Commit,
  then follow `workshop\UPLOAD.md`. `upload-workshop.ps1` rebuilds the package, posts the change notes and
  description, and replaces the page's screenshots with `workshop\screenshots`. Without `-Visibility` the
  item's visibility is left as it is. The uploader needs Java 22 or later; the mod itself must stay Java 8.
  Close every game first. After uploading, `-Check` shows what Steam has.

## Conventions

- Report what was tested and what was not, separately and plainly. Most of this project's risk sits in play between two PCs over Steam.
- Work on a branch, then a pull request to `master`.
- Docs are written in plain words, without jargon, in British spelling.
- Commit messages say what changed for the player or the tester, not which lines moved.
