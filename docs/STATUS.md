# Where Delver Multiplayer stands

What has been released, tested and not tested, kept up as it changes. What changed for players is in `../CHANGELOG.md`.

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
  player (`Monsters`, `Sight` in a level of floors), movement that may be lost (Steam's unreliable sends; a new protocol). `HOW-IT-WORKS.md` "What a run costs" has the numbers.
- **0.6.2 (2026-12-26, uploaded that day)**: players set up with **Harminoff's Mod Loader**, a Workshop item of its own
  (a repository of its own, delver-mod-loader), with no launch
  line. The old line and `setup\DelverMultiplayerSetup.jar` go on working and must stay for good. The loader's item id is
  only in `workshop\loader-id.txt` (`{LOADER_ID}` in the texts); nothing uploads while that is empty. The Multiplayer
  window works with a controller (tried with made-up presses, `pad` steps; not with a real one). Steam Deck through Proton
  is what it is made for but nobody has tried it. Still protocol 6. 0.6.1 (2026-12-18) moved the pause menu's button.
- **0.6.0** (2026-12-17, uploaded when the owner asked: the dropped orb, and Custom Game's levels of floors; the commit headed "Release 0.6.0"). Before it 0.5.3 (2026-12-16, uploaded when the owner asked; 0.5.0, 0.5.1 and 0.5.2 went up on 2026-12-14), on the Steam Workshop as item **3855135530**, which is **public** (the
  owner asked for that on 2026-12-13). 0.3.5 was uploaded from commit `f0803a7`; 0.4.0 and 0.5.0 are the
  commits headed "Release 0.4.0" and "Release 0.5.0", and 0.5.1 is `accaceb` ("Release 0.5.1: ...").
- **0.4.0: up to eight players, as many as the host chooses (four until it does)**, with monsters tougher
  for the number of players. Merged in pull request 10 (merge commit `8e09e6b`), uploaded on 2026-12-13 when
  the owner asked. Protocol 5: a 0.3.x game and a 0.4 game refuse each other. See `HOW-IT-WORKS.md` "More than two
  players" says what was tested (two to four games on one PC by address, the party size with up to eight)
  and what was not (anything over Steam with more than one joiner). The Workshop text and pictures show
  eight players (how they were taken: `workshop\UPLOAD.md`).
- **0.5.0, the mod check** (2026-12-14, uploaded when the owner asked; built on branch
  `claude/suspicious-edison-23dbab`). Protocol 6: a 0.4
  game and a 0.5 game refuse each other. Everyone in a run must have the same mods that change the game;
  `HOW-IT-WORKS.md` "Mods" says how they are told apart and what was tested (by address with stand-in mods) and what was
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
- From 0.6.0: Custom Game's levels of floors (`Floors.java`, `HOW-IT-WORKS.md` "Custom Game's
  levels of floors"; `Link.FLOORS`, 9). Tried from Custom
  Game's repository with its `tools\coop-pair.ps1`.
- Built and tested with two games on one PC: shared level, monsters, loot, doors and traps, stairs
  together, the way out of the dungeon and the win, knock-down and revive, a co-op save of its own, things
  in flight (arrows, spells, bombs, explosions), what the host's world does to the joiner (knockback,
  pushes, status effects, teleport traps), monsters' status looks, the level's sounds and linked lights,
  menus that don't stop the world while connected, the waiting room, Steam lobbies and invites, public
  games, safe loading of what the other game sends, the Multiplayer menu, figure choice, name tags,
  monsters' back views.
- **Two PCs: played once** (2026-12-14, on 0.5.0). Two players met over Steam, by the public
  list: the lobby, the P2P connection, the mod check, the waiting room,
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
- Current limits, in full: "What it does not do yet" in `HOW-IT-WORKS.md`. The main ones: co-op only, no other way of playing yet; players hurt each other only with bombs and
  thrown potions (0.5.3);
  the whole party is always in one level; Windows, and Steam Deck through Proton untried; no classes; only monsters' health (and their
  experience) is tuned for the number of players, by a first guess (0.4.0; nothing in 0.3.5); the run lives on the host's PC and ends for all when the host leaves; an item can exist twice after a host crash; a partner can still crash
  your game (memory) or cheat with their own character and drops; public games have no block list or chat,
  and the list shows six runs with no paging.

### What is left, in the order last agreed (2026-12-13)

1. More two-PC play (a first game was played on 2026-12-14; see above), and releasing 0.5.1.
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

## Open questions (not to be started unasked)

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
