# Things that cost time once

How the game and the tests behave where it is not obvious. Search here before working on a part. More of the kind is in
[HOW-IT-WORKS.md](HOW-IT-WORKS.md), "Found along the way".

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
