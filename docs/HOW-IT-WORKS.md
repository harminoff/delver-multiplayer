# How Delver Multiplayer works

A code mod for [Delver](https://store.steampowered.com/app/249630/Delver/) 1.08 that puts two or more players in the
same dungeon (see [More than two players](#more-than-two-players)). The host's game runs the world: its monsters, items, doors and traps are the ones both players
see, fight, pick up and use. The first co-op rules (stairs, downed and revive, shared loot and experience)
are in. Most of it has been tested with games on one PC; one game has been played between two PCs, over Steam, with two
players (0.5.0).
The rules it is being built towards are in [RULES.md](RULES.md). The current version is **0.7.0**, for as many players
as the host chooses, with a mod check (see [Mods](#mods)), on the Steam Workshop (see [Getting it](#getting-it-steam-workshop)); what changed in each version is in
[CHANGELOG.md](../CHANGELOG.md).

## What it does

- One game hosts, one joins.
- The host sends the level it is standing in, the same bytes the game writes to a save. The joiner loads
  them in place of its own level and is put where the host stands.
- Each game sends where its player is twenty times a second, and shows the other player as a sprite: one of
  the game's own monsters, which that player chooses for themselves (F7; the thief unless they choose
  another), with their name over their head in the game's own in-world text.
- The host's game runs the monsters. They go for whichever player is nearer, stop at that player's body,
  and their swings, arrows, spells and explosions hit that player. What reaches the joiner is sent to the
  joiner's game: a swing is rolled against the joiner's own armour, and an arrow, spell or explosion lands
  as the host worked it out. So does what the host's world does to move the joiner or put a spell on them:
  a monster's knockback (only when its swing lands, as the game has it), the push of an explosion, and a
  status effect an explosion puts on whoever it reaches (slowed, poisoned, ...); the joiner's game does each
  by the game's own rules.
- The joiner sees the host's monsters: where they are, their sprite frame, new ones as they appear (sent
  whole, as a save would hold them), and gone when they die on the host. The two games number the level's
  monsters the same way and check that they agree after every level change. The joiner's game runs no
  monsters of its own.
- The floor changes only when both players are at the same stairs: press Use on them and stay within a tile
  and a half. Warps between levels wait the same way; where a warp is set off by
  another trigger (the portal in the place a new game begins in), standing at that trigger once the warp has
  fired is being at the warp. The host's game then takes the stairs and the joiner
  comes along. A button that opens stairs (the camp's stairs down have one beside them, and a Use there lands
  on the button) counts as those stairs (0.5.1). Waiting lines say what to do: "Go there and press E: the
  party goes down together". As a last check the mod stands at the game's level change screen: a change of
  floor the party has not agreed to is held back, and that player waits at the stairs instead.
- Players see each other on the map (0.5.1), each in a colour of their own, the same in every game. On the
  small map in the corner a player near by is a square, and one further off is an arrow on the map's edge
  pointing their way. On the whole map (the map key) each is a square with their name. A knocked-down player
  flashes red and is named "(down)"; an out player is a grey square where they fell. Players show in parts of
  the level this game has not seen too; the map itself fills in only where its own player has been.
- Quick messages (0.5.1): T, then a number from 1 to 9, says Thanks, Over here, Help, Wait, Let's go, Yes,
  No, Sorry or Take this. Everyone else sees who said it and where they are from them ("Ben: Over here! (to
  your left, 5 tiles)"), the words over that player's head for a few seconds, and hears a sound. Only the
  number is sent: each game shows its own words, and nothing anyone types is ever shown. The host checks each
  message and how often a player speaks before passing it on, and every game checks again.
- Escape works as alone while others are connected (0.5.1): it opens and closes the pause menu and closes the
  menu on top, and the world goes on. In the Multiplayer window it goes back a page.
- The way out of the dungeon (the door, or the stairs up, of Dungeon 1) waits for the party like any
  stairs, and the orb counts in either player's pack. Without it, a Use on the way out shows the game's own
  "cannot leave without the orb" in that player's game and nobody waits there. With it, the party goes out
  together: the host's game makes the game's own escape (to its ending level, which the joiner is sent like
  any level), and in the ending the first player to finish, host or guest, finishes it for everyone: each game
  shows its own win screen (0.5.3, `Victory`). The escape begins in both games when either player picks up the orb: the harder monsters, the music, and
  which people and triggers a level keeps follow it, so both games agree.
- A co-op run has a save of its own on the host's PC, apart from the three single-player slots, which the
  mod never reads, writes or deletes. Every player starts a run with a new character, at the camp: a co-op
  run never begins in the game's tutorial (the run's progression is marked as having seen it). The joiner's
  character is kept in the host's save, and the same player gets it back on rejoining.
- A player at zero health is knocked down, not dead, with 16 seconds to be revived (2 less each further
  time in a run, never under 4). They can crawl slowly. The other player stands over them and holds Use for
  3 seconds; the time stops meanwhile, and they get up with a quarter of their health. Out of time, they
  are out until the party takes the stairs (or a warp): their view follows the other player, who goes on
  alone, and they stand beside them on the next floor. Monsters leave a down player alone. When nobody is
  left standing, the run ends in both games as an ordinary death does.
- What flies is seen in both games: monsters' arrows and spells, each player's arrows, spells and thrown
  items, lit bombs and thrown potions, and the explosions they end in. Each game sends what its own side
  has in flight, and the other shows a copy of it that never runs, so what it hits is still worked out in
  the game it was shot, cast or thrown in, as before. A spell's burst and a bomb going off are shown the
  game's own way where nobody can be hurt by them, except that a bomb or thrown potion hurts this game's
  own player too (0.5.3). An arrow of the joiner's that misses and lands goes
  to the host's level like anything the joiner drops, for either player to pick up.
- The joiner fights the host's monsters with any weapon, bow, wand or thrown item. Hits land on the host's
  real monster with the game's own rules (hurt, knockback, stun, poison, fire, slow, paralysis). Health
  stays in step, and a monster that dies dies in both games, leaving its corpse. Each player has
  their own experience and kill count: a kill and its experience go to the player who hurt the monster
  last (burning, poison and traps count for whoever hurt it last). The players hurt each other only with
  bombs and thrown potions (0.5.3).
- Both players share one set of items. What one picks up is gone for the other (the host decides who was
  first); what one drops, or a dead monster or broken crate leaves, the other can pick up. Gold belongs
  to whoever picks it up, and a player can give some to another (0.5.3; before, it was split evenly).
- The level's doors, buttons, Use triggers, movers (gates, platforms, pressure plates, falling floors),
  spikes and breakables are the host's in both games. The joiner's game runs none of them on its own. A
  joiner's Use on a door or button is done by the host's game with the joiner's keys, and a joiner's hit on
  a crate breaks the host's. The host's plates, touch triggers, spikes and traps react to the joiner, and a
  teleport trap (stepped on, or set off by a trigger) sends the joiner where the game sends whoever stands
  on it, with the game's own flash.
- The joiner hears and sees what the host's level does: a button or trigger going off makes its sound and
  shows its message in both games; a linked light switches in both, whatever switched it (a button, a
  trigger, a door, a breakable or a mover), and so do linked particle emitters; a mover makes its start,
  running and stop sounds; a trap clicks before it goes off.
- The host's monsters show their status effects in the joiner's game: burning (with the game's flame on
  the monster), poisoned, paralysed, slowed (the game's white look) and invisible, as the host's game has
  them.
- No menu stops the world while two games are connected: not the pause menu, the map, a level-up, a
  message or the options, in either game. Alone, the game stops under them; together the host's world goes
  on, and so does the joiner's game, as it already does under the game's character screen. A player with a
  menu open stands still and can be hurt. When the other player leaves, a menu still open stops the game
  again, as alone.
- Players meet in a waiting room before the run starts: the host sees who has come in and how they look,
  the joiner ticks Ready, and Start begins the run in both games at once. A friend is found from the Steam
  friends list, by an invite, or by address. A host who ticks Public lets anyone on Steam find the run under
  Find a public game and join it.
- What the other game sends (levels, items, monsters, characters) is loaded only as the kinds of things a
  game holds, so a stranger's game cannot make yours build anything else; a message that can't be read is
  dropped on its own.
- Monsters show their backs. Delver draws every monster from the front, whichever way it goes; with two
  players one of them often sees a monster from behind. The mod ships back sheets for the game's own
  monster sheets (`mod\DelverMultiplayer\backs`; made ahead of time from the game's sprites with an image
  model, every frame of a monster redrawn in one picture and then cleaned up to the monster's own colours
  and outline, each one picked by eye), used only when the sheet the game loaded is exactly the
  game's own; any other sheet (a texture mod's, an HD mod's, a mod's own, one with no shipped back) gets a
  back painted from it when it loads. Each game draws a
  living monster from behind while it faces away from that game's camera: going for the other player, say,
  or walking off. Which way a monster faces is worked out by the host's game (the player it goes for, else
  the spot it walks to, else the way it last went) and sent with its position; which side is seen is each game's own. This works in
  a hosted game with nobody joined yet too, but not in single-player.

## More than two players

Version 0.4.0, released on 2026-12-13, takes a run from two players to as many as the
host chooses (four until it chooses; up to eight until 0.7.0, which has no limit of its own): one host and all who join. The rest of this file still describes play between two ("the other player",
"the joiner"); read it as "each other player" and "each joiner". What is different with more than two:

- The host stays in the middle. Each joiner is connected only to the host; what one joiner's game says about
  its own player (where it is, what it shot, that it is down, that it is at the stairs) goes to the host,
  which passes it on to the other joiners. Every player has a number: the host is 0, joiners get 1, 2, 3
  from the host. The host tells every game who is in the session by name and figure only.
- **How many players.** The host sets it in its waiting room: a line "2 of 4 players" with **Fewer** and
  **More** buttons. The same line, with the buttons, is on the Multiplayer page of the pause menu while the
  host plays the run, so it can be changed during a run too. It never goes below the players already in, nor
  below two, and takes effect at once: who is let in, the free places every game in the room
  shows, and the Steam lobby's full mark. It is kept in the host's settings (`players`) for the next session.
  A player beyond it is told "The party is full (N players)", in the room and in the run alike. Every guest's
  room page shows the host's number, which the host sends at the end of its room message.
- **Past eight** (0.7.0): Fewer and More go in larger steps (`Session.nextSize`: 10, 12, 14, 16, 20 ... 32, 40 ... 64, 96 ...).
  The waiting room and the Give gold page show eight players at a time, with **Next**; `Session.names` names five of more
  than seven and says how many more; the ping panel shows the eight with the longest round trips. A guest who comes to the host's
  side stands on the free tile that is theirs by their number (`Session.placeJoiner`; before, all took the same one). In the
  wilderness, where a run begins, no tile counts as free and everyone stands where the host does. Colours on the map repeat
  after eight players.
- In the code: the ceiling is one constant, `Session.MAX_PLAYERS` (250, what a Steam lobby has room for), and `Session.partySize()` is the one
  answer to how many players a host's room and run take (the setting, or the test option `party=N`). Nothing
  else assumes a number. Everyone in a run needs the same version
  of the mod: the wire protocol is 7 (0.7.0), and a game that says another number is refused.
- **Tougher monsters.** A monster's health, and the most health it can have, is multiplied by 1 + 0.5 for
  each player beyond the first: x1.5 with two players, x2.5 with four, x4.5 with eight. Its damage and the
  number of monsters stay as the game makes them, and bosses get the same as the rest. The host's game gives a
  monster this once, the first time it sees it, counting everyone in the session at that moment (knocked-down
  and out players count). A host playing alone leaves monsters as the game made them; those get it when
  someone joins. The monster keeps it: a player joining or leaving later changes
  nothing for monsters already there, and one that appears later gets the count then. It is worth its
  experience times the same number, rounded, to whoever kills it; a kill still counts as one. The 0.5 is a
  first guess, one number in the code (`Toughness.PER_PLAYER`), to be tuned after play. A co-op save made
  before this gives each level's monsters their toughness once, the first time the level is loaded, for the
  players in the session then. Nothing changes in a single-player game.
- The rules for more than two (who a monster goes for, stairs, revive, gold, joining and leaving) are in
  [RULES.md](RULES.md).
- In the code: `Peer` is one other player as this game knows them, `Main` keeps the list (`main.peers()`),
  and a `Feature` is told who a message came from and when a player joins or leaves. The contract is written
  at the top of `Feature.java`; which messages the host passes on is in `Link.relayed`.
- Testing: `tools/run-party.sh [--fresh | --fresh-coop] "<host options>" "<join 1 options>" ["<join 2
  options>" ...] [port]` starts a host and one joiner for each further option string, each with its own
  identity, settings file, scratch slot (21 to 27) and log (`test/join.log`, `test/join2.log`, ...), up to
  seven joiners each in a window of its own, named Ava (the host), Ben, Cy, Dee, Eve, Fay, Gus and Hal unless
  its options say `name=`. A new player can only join at the camp, so a test that goes below it first runs a short party at the camp with
  `--fresh-coop` to make every joiner a member of the run, then the real test without it. New options:
  `spot=DX:DY`, `pace=D`, `face=A`, `party=N` (the host's party size, over its setting), `others=N`
  (CoopTest: wait for N other players), `deep`, `revive=T@S` (whom to revive, by number), `hazardfor=N`,
  `hop=T:DX:DY`, `loot=party`; each is described at the top of its test class. With `arena` each joiner
  stands on a tile of its own (player 1 two tiles along the run, as before; 2 three, 3 four, 4 one; 5 to 7
  beside the run). The test line every two seconds ends with the game's frames a second.
- Tested on 2026-12-13 with two, three and four games on one PC, by address, no exceptions in any log and
  the decoy saves unchanged: the two-game stairs and revive, fight, loot and fixtures tests as before; with
  three and four games, everyone seeing everyone at the camp, a fifth game refused as full, one joiner
  leaving and coming back, the waiting room with four rows, stairs that wait for and name the last player,
  the host revived by the second joiner, a skeleton going for the third joiner and then the second when that one came nearer (its hits reaching each of them and nobody else, the second joiner's sword hits counting on the host), and the loot script (gold split four ways to the coin, every race
  with one winner, nothing doubled or lost over two floors).
- Seen only in the separate tests of each part, before they were put together: a second joiner's kill and its experience, an archer and an explosion on a second joiner, doors, buttons and plates used by a second and third joiner, two revivers at once, an out player's view, and the run ending with all three down.
- The party size, tested on 2026-12-13 on one PC by address, no exceptions and the decoy saves unchanged:
  More and Fewer in the host's room, with the number and the free places following in a guest's room; Fewer
  stopping at the players present; size two refusing a second joiner in the room and in a run, size three
  (by `party=3`) refusing a fourth game; the size lowered to two and raised again from the pause menu while
  hosting a run, with a joiner refused in between; six and then eight games brought through the room into the
  camp, every game showing every other player by name on a tile of its own. Eight games ran at about 60 frames
  a second each (six games: the same); the PC (a 14-core desktop, 32 GB) used about 30% of its processor in
  all, against about 20% before the games started, peaking near 60% while the games loaded the level, and the
  games together about 4 GB; no timeouts or dropped connections. The room's page with eight rows is shrunk to about 85% in a 1280 by 720
  window and stays readable. Played further than the camp with more than four: nothing.
- Past eight, tested on 2026-12-29 on one PC: ten real games together in the wilderness and, all nine guests coming back at once,
  in Dungeon 1, each on a tile of its own; a waiting room of 21 opened, filled and started by the menu, the size chosen with More
  (pretend players, `run-crowd.sh --attach`); 161 in a flat maze with 100 monsters, player numbers past 127 among them (60 frames a
  second, 800 KB a second from the host, no monster missing or left over); a Steam lobby made with room for 250. Not tested: more than ten real
  games, monsters' health with a big party in a fight, a big party on a real internet connection.
- Not tested: anything over Steam with more than one joiner (the lobby's "full" mark, who the host lets
  connect, invites); warps and the way out with three or more; a gold split while someone is down or out;
  two PCs, as before.

## Mods

From 0.5.0 everyone in a run needs the same mods that change the game; mods that only change how the game
looks or sounds are each player's own business.

- **Which mods count.** A mod changes the game if it has code (a `java\main.txt`, `.class` or `.jar` file:
  what the code mod loader uses; an author's sources or build leftovers beside them are not counted), or
  files the game plays by: anything under `data` (items, monsters, entities, `game.dat`, `tiles.dat`, the HUD,
  dungeons, messages, `excludes.dat`) except `spritesheets.dat`, `walltextures.dat`, `shaders.dat`,
  `strings.dat`, `splash.dat` and pictures; anything under `generator`, `levels` or `maps`, except the
  `*-splash.bin` scenes behind the title, death and win screens; and any `.dat`, `.bin` or `.json` file
  elsewhere (the game reads levels as `.bin` and `.json`), except `modInfo.json`. A mod with none of these
  (pictures, textures, sounds, music, shaders, fonts, meshes, words) is "only for you". Delver HD and this mod
  are never counted: by their Workshop ids, or by the class their `java\main.txt` starts (`hddelver.` or
  `delvermp.`), so a copy of either that starts another class counts. A mod is known by its Workshop id (from
  its `modInfo.json`, or its Workshop folder's name), else by its folder's name, and its version by a hash of
  the files that count. Nothing else about it is sent, and no log line holds a path, which could hold the
  Windows user name.
- **Joining.** The joiner's game sends its list; the host's game sends its own back, then refuses a joiner
  whose list is not the same (a mod missing, one the host does not use, another version of one), saying
  which. The refused joiner's window opens on **The host's mods**: each of the host's mods with "you have it",
  "off" and **Switch on**, "other version" or "missing" with "Workshop item N" and **Open page**, or "ask the
  host" for a mod that is not on the Workshop; then each of the joiner's mods the host does not use, with
  **Switch off**. The page also says "Workshop mods can run code on your PC: get only mods you trust."
  Mods are never sent between games.
- **Never subscribed for the player.** An id in another game's list, or in a lobby, could name any Workshop
  item under any made-up name, and a new item is switched on, its code run at the next start. So the mod
  never subscribes to anything: **Open page** opens the item's Workshop page in Steam's overlay (or the
  browser without Steam), where Steam shows its real title and the player subscribes if they want it.
- **Mods**, on the Multiplayer page and in the waiting room, lists every mod you have: "Changes the game
  (everyone needs it)" with a tick box each, and "Only for you (art, sound)". Two mods of the same name are
  told apart by a line under each ("from the Workshop", "in the folder mods/..."). A switch is saved the
  game's own way, as its Mods menu does (`save\modslist.dat`). Switching works on the main menu, outside a
  session, or in your waiting room while nobody is in it. For a player in someone's room or run, Mods shows
  the host's list against theirs.
- **When a switch takes effect.** A code mod is loaded only when Delver starts, and so are a data mod's
  `game.dat` and `tiles.dat` and its pictures' and words' definitions; `excludes.dat` adds to a list the game
  never empties. So a code mod switched on or off, a data mod switched on that has any of the start-only
  files, and a data mod switched off that has `game.dat`, `tiles.dat` or `excludes.dat`, wait for Delver to be
  started again: until then the game neither hosts nor joins and says "Restart Delver first: ... since it
  started". Any other data mod switched counts from the next run. This is judged against what the game
  started with: a mod that changed on disk since (a Steam update, an edited folder), went away (unsubscribed)
  or arrived (a finished download) counts as switched, by the same rules, and is logged. A folder is looked
  at again when its files change (checked every few seconds). While a co-op run is being played the game is
  never asked to look for its mods again, so a download that finishes then joins nothing.
- **Changes in the waiting room.** A guest may still switch mods in the game's own Mods menu while in a
  room. Their game tells the host its list again whenever it changes (with each room message), the host
  checks every guest's latest list at Start, and a guest's game checks its own list against the host's once
  more when the run starts, and leaves with "Your mods changed and are not the host's any more" if it is not.
- **More than 64.** A list holds at most 64 mods that change the game; a game with more neither hosts nor
  joins, and says so.
- **Before joining.** A host's Steam lobby carries its list (and a short signature of it), kept up to date
  every few seconds, so **Join a Steam friend** and **Find a public game** mark a run that "needs other mods",
  with a **Mods** button.
- **The saved run** remembers the mods it was last played with (`save\20\delvermp\mods.txt`). Continuing it
  with others shows "This run was played with other mods" in the waiting room, with what changed, and is
  allowed.

## Custom Game's levels of floors

Custom Game (Workshop item 3857804938) lays several floors side by side in one level, drawn stacked. When the last
game its host began from the menu was a Custom Game (Delver: Expeditions 0.3.1; before that, when a style was chosen in
Custom Game's menu), a new co-op run is played in one such level (from 0.6.0 and Custom Game 0.2.0), for any
number of players. `Floors.java` is this mod's side, found by name; without Custom Game, or with it off, nothing changes.

- **Sending it.** The host sends the level as any other, and just before it the layout (`Link.FLOORS`, 9).
- **Monsters.** Distances between a monster and a player are taken as if the floors were stacked, so a monster goes for
  the nearest player it can see, on its floor or through a hole; a turn against a player on another floor is Custom
  Game's (with the player's stand-in moved to the stacked spot). Custom Game gives every other monster off the host's
  floor its turn; which game's turn it is is settled once a frame, whichever mod runs first.
- **Experience.** Custom Game holds back a monster's experience off the host's floor; a joiner's kill still gets it, once.
- **The way out** is the level's door: it waits for the party and opens when anyone carries the orb, as the dungeon's does.
- **The orb is never lost with a player** (from 0.6.0, in any level): a carrier who runs out of time puts it down where
  they fell, and one who leaves or whose game closes leaves it where they stood, taken out of the character kept for
  them. 0.5.3 kept it in their pack. A player who is only knocked down keeps it.
- **Out until the next floor.** A level of floors has no next floor, so a player who is out is back beside the player
  who got there when a standing player stands on a floor the party has not been on: before the orb is taken, one deeper
  than any; after, one higher than any since. A player who is out watches the others on any floor.
- Name tags, which way monsters and players face, and the stand-ins' walk are worked out from the stacked spot.

Tried with two and three games on one PC, on a 3-floor pit, maze and dungeon: Delver: Expeditions' docs/HOW-IT-WORKS.md, "Co-op", has
what was tried. Not over Steam.

## What it does not do yet

- From 0.5.1's additions: there is no typed chat, only the nine quick messages, and no way to mute one player's.
  A gamepad cannot open the quick message list (the Multiplayer window works with one, 0.6.2). A knocked-down or out player gets no Escape, map or inventory
  (the game skips them for a dead player). The small map shows the other players by colour only, and with six
  or more some colours are close. None of 0.5.1's additions has been played between two PCs or with a real
  gamepad. A change of floor the backstop holds back leaves that level without torch flames until the next.
- A copy of something in flight is drawn where its own game last said it was, carried on along its speed:
  for an instant an arrow can be drawn up to about a tile off. A sound something makes in flight or on
  hitting (an arrow striking a wall) plays only in its own game; a burst or an explosion makes its sound in
  both. The joiner's explosions don't set off the host's potions lying near them (in the joiner's game such
  a potion stays whole, as it does in the host's).
- The speed, shield, drunk and slowed-time effects show nothing on a monster in either game. A status effect
  put on the joiner is sent as its kind and how long it lasts: one with numbers of its own (a stronger
  poison, say) is the game's ordinary one of that kind in the joiner's game.
- A particle emitter that bursts once and is set off by a door, a breakable or a mover bursts only on the
  host (one set off by a button or trigger bursts in both; one that keeps going switches in both, whatever
  set it off). A sound the game makes for a door, spikes or a breakable already played in both games; other
  sounds of the host's level (a monster's footsteps aside) may still play only on the host.
- The other player is drawn as the monster they chose, whatever they carry. They show their back while they
  look away from you (that monster's back from the back sheets, front or back settled as for a monster);
  knocked down, they lie as the game draws it. A partner on 0.3.2 or before sends no choice and is drawn as
  the thief, and their game shows you as the thief. The name tag is hidden by walls in front of it, as the
  game's own text is, and takes the level's fog; a letter the game's font lacks shows as a question mark.
- With a texture mod, or any sheet that is not exactly the game's own, the back views are worked out by a
  program, not drawn, and some look it: a zombie's forward-reaching arms read as a hat brim, a skeleton keeps
  its ribs, the animated skull is a blue blob with a pale patch, and a worm keeps its red feelers. A texture
  mod that changes a single pixel of a sheet loses that sheet's shipped backs. There are only fronts and backs, no side views; a monster that is dying or
  dead, a corpse, and everything that is not a monster keep the game's art. A down player's own screen shows 1 health, and the
  pause menu doesn't open while down. A player who is out goes from one standing player to the
  next with attack, and hears what is round the one they watch (0.5.3), but running water still from where they fell, and holds down a pressure plate they fell on.
- Where the stairs up from Dungeon 1 lead is the host's player's: a player who came down by a warp they can
  go back through (the camp's way into its first level) goes back to the camp by them, as in the game alone,
  and the joiner's game follows the host's on it.
- The joiner's character is kept the moment the host receives it, but the host's levels are saved only at a
  level change or on leaving. If the host's game crashes, an item the joiner took since then exists twice.
- What the other game sends (levels, items, monsters, characters) is loaded only as the kinds of things a
  level, an item or a character holds (`SafeLoad`): the other game cannot make yours build anything else.
  But a hostile or broken partner can still make your game use a lot of memory or stop (a level that says
  it holds a huge list), and can cheat: their own character, and the items they drop into the host's
  level, are theirs to make up.
- As many players as the host chooses, but only up to four have played past the camp in tests
  of shared play (ten have stood together on the first floor). Made for Windows, and to run on a
  Steam Deck through Proton, where nobody has tried it yet; the native Linux Delver has no `delver.exe` and is not
  supported. Every player needs the mod, on 0.5 or later (0.4 and 0.5 refuse each other). Everyone plays the game's one
  character; its unused classes (rogue, archer, wizard) are not offered.
- Only monsters' health (and so their experience) goes up with the number of players, by a first guess
  nobody has played with yet (x1.5 for two). Their damage, their numbers and the loot are as in single
  player.
- The run lives on the host's PC. When the host leaves or their game closes, the session ends for all and
  the run is saved there; the joiner cannot go on with it alone, and nobody takes over as host.
- Public games, as built: a stranger is known only by the name their lobby gives; Remove keeps a player out
  of that waiting room only, and there is no block list and no chat. The public list shows the first six
  runs Steam returns (Steam is asked for at most 50 of this mod's lobbies, friends' included), with no
  further pages. A player on 0.3.4 or before has no public list, and a host on 0.3.4 or before is never
  public.
- The keys F7, F9, F10 and F11 still do what the menu does, beside it; the tests press them.
- The mod check (0.5.0) goes by where a mod's files are, not by what they do: a mod that keeps play data
  somewhere the game would never read it is counted, and one that changes play only with a picture (a
  level drawn as an image under `textures`, say) is not. A mod not on the Workshop is known by its folder's
  name, so two players must have it in folders of the same name. The joiner cannot get a mod from the host,
  and the game subscribes to nothing: it opens a Workshop item's page, and the player subscribes there.
  Opening a Workshop page in Steam's overlay, and the lobby's list of mods between two Steam accounts, have
  not been tried (test games open no page, and one account cannot be both players).
- Joining through Steam has been played between two PCs once (2026-12-14, on 0.5.0): a stranger found the
  public run in the public list and joined, two players in all. Not yet played: an invite sent and accepted,
  a friend joining from the friends list, more than one joiner over Steam. One Steam account cannot be both
  players, so on this PC only lobby creation and the stand-in for Steam's packets can be tested (see "Found
  along the way").

## Getting it (Steam Workshop)

Subscribe to Delver Multiplayer on the Steam Workshop (item 3855135530) and to Harminoff's Mod Loader, which Steam
offers with it, and run the loader's installer once: on Windows `Install.cmd` in the loader's Workshop folder
(`steamapps\workshop\content\249630\<loader id>`), on a Steam Deck its `install.sh` with Proton forced for Delver (not
tried yet). That does for all our mods; there is nothing to put in Delver's launch options. The page has the steps
([workshop/description.txt](../workshop/description.txt)); the loader's id is only in `workshop\loader-id.txt`.

Delver 1.08 loads only data, art and shaders from mods. This mod is Java, so it needs a code mod loader. The new one is
a jar beside the game that `delver.l4j.ini` has `delver.exe` start Java with, and changes nothing of the game's.
Delver HD is not needed: nothing in this mod's code uses it, and the test games run with this mod alone.

**The old launch line.** Up to 0.6.1 each player put a line in Delver's launch options:

    "C:\Program Files (x86)\Steam\steamapps\common\Delver\jre-x64-windows\bin\javaw.exe" -jar "C:\Program Files (x86)\Steam\steamapps\workshop\content\249630\3855135530\setup\DelverMultiplayerSetup.jar" launch %command%

It goes on working, so nobody who is set up need do anything, and it may be taken out once the loader's installer has
been run. For those who keep it, `setup\DelverMultiplayerSetup.jar` stays in the item, at that place, for good: with the
file gone Java fails and Delver does not start. It runs on the game's own Java each time Delver starts. The older
loader (two classes added to `delver.jar`, from the Delver HD project) is put in if it is missing, and again after a
Delver update, keeping the untouched jar as `delver.jar.original`; then the setup starts the game and writes what it did
to `multiplayer-setup-log.txt`. When Harminoff's Mod Loader is in (`delver.l4j.ini` names an agent's jar that has the
loader's class in it) it leaves `delver.jar` alone; when the ini names a jar that is not there, which can keep Delver
from starting, it says so. With both loaders in, a mod still starts once. Steam takes one launch line, and Delver HD's
does as well as this mod's (scenario 6): a player who unsubscribes from the mod whose line they use must take it out.
`check` says what the setup would do and `uninstall` puts the original jar back. The setup's source is in
`setup\`; the loader there is a copy of Delver HD's and must stay identical (see `setup\loader\FROM.txt`).

To put it on the Workshop: `tools\package-workshop.ps1` makes and checks `dist\Workshop\DelverMultiplayer`,
and `tools\upload-workshop.ps1` uploads it (see `workshop\UPLOAD.md`). `tools\workshop\test-setup.ps1`
tests the setup against a stand-in Steam library in `test\steamlib`.

## Build and install

    .\tools\build.ps1 -Install

compiles `mod\DelverMultiplayer\src` against the game's jar (JDK 9 or later, targeting Delver's Java 8) and
copies the mod into the game's `mods` folder. `-InstallTo <folder>` installs into another copy of the game.

## Play

The main menu and the pause menu each have a **Multiplayer** button. It opens a window, made of the game's
own menu parts, with everything the keys below do and what used to be set in text files:

- **Host a co-op run** (or **Continue the co-op run** when one is saved, with **Host a new run** beside it)
  opens your **waiting room** (below). No game starts until you press Start.
- **Join a Steam friend** opens a list of your Steam friends who are hosting a co-op run right now, each
  with a Join button (a friend whose party is full, or who has another version of the mod, is listed
  without one). The list looks again every few seconds and has a Refresh button; without Steam it says so.
  F10 still joins the newest without asking.
- **Find a public game** lists the runs anyone may join, friends' or strangers': each host's name, and
  whether they are still in their waiting room or playing (waiting rooms first). A full run, or one with
  another version of the mod, is listed without a Join button. It looks again every few seconds and has
  Refresh; without Steam it says so.
- Or type the host's address and press **Join**. The address is remembered.
- **End the session** (host) or **Leave** (joiner), once a session is on.
- **Give gold**, in a run with others (0.5.3): choose how much with Less and More, then press the player's button.
- **Your player**: your name (when Steam does not give one), the figure your partner sees you as, with its
  picture, whether names are shown over heads, whether quick messages are on (0.5.1), and **Show ping while playing**
  (0.7.0): a small panel under the small map with this game's frames a second, the round trip to each player (green,
  yellow from 150 ms, red from 300; a guest sees only the host's), "late" and how long when what they say was held up in
  the last second, and the kilobytes a second going up and down. It is off unless ticked.

Escape in the window goes back a page, and closes the window from its main page or the waiting room (0.5.1).
It never leaves a room or a run.

**In a run** (0.5.1):

- **T, then 1 to 9** says a quick message to everyone: 1 Thanks, 2 Over here, 3 Help, 4 Wait, 5 Let's go,
  6 Yes, 7 No, 8 Sorry, 9 Take this. T again closes the list. While the list is open the number keys don't
  use the hotbar. If T is one of your key bindings, the next free letter of Y, G, H, B, N, U, Z, X, V is used
  (the tick box in **Your player** says which); `quickkey` in `multiplayer-settings.txt` names another.
- **T, then 0** opens the Give gold page (0.5.3).
- **The map** shows the other players: squares and edge arrows on the small map in the corner, squares with
  names on the whole map.
- **The stairs** take the party only when everyone has pressed Use on them (in the camp, on the button beside
  them) and stayed there.

- **Mods** (0.5.0): your mods, those that change the game with a tick box each (see [Mods](#mods)). After a
  join refused for mods the window opens by itself on **The host's mods**, with what to do for each.

**The waiting room.** It shows the run you are about to play (a new one or the saved one), both players
with the figure each is drawn as, and whether the joiner is ready. A friend who joins you (from their list,
from your invite or by address) arrives here first, and their window opens on the room by itself. The joiner
ticks **Ready**, or presses **Leave the room**. The host has:

- **Public: anyone can join**: ticked, the run shows under Find a public game for anyone on Steam, with your
  Steam name, and anyone may join it; unticked (the first time), only your friends. It is remembered in
  `multiplayer-settings.txt` and can be changed while the room or the run is open.
- **Start the run**: starts the run for both games at once (once the joiner is ready; alone, at any time).
- **Invite a Steam friend**: your online Steam friends, six at a time, each with an Invite button. Steam
  shows them a message with a button to join; it is sent only when you press it.
- **Fewer** and **More** (0.4.0) beside "N of M players": how many players the run takes, never
  fewer than are in the room. Every guest sees the number. It is remembered, and can be changed while
  hosting the run from the pause menu's Multiplayer page.
- **Remove** the player in the room: they are told, and cannot come back into this room.
- **Close the room**: the player in it is told, and nothing is started.

Back closes the window and leaves the room open; the Multiplayer button shows it again. A run already being
hosted (F9, or started from the room) still takes a joiner at any time, straight into the game, as before.
A joiner with 0.3.4 or older is told that the host is in a waiting room and to update, or to join once the
run has started.

A line in the window, and at the foot of the main menu, says where multiplayer stands ("Connecting...",
"Hosting: waiting for a player", why a join failed). The keys still work as shortcuts:

| Key | |
|-----|---|
| F9 | host the co-op run: continue it if one is saved, otherwise start one with a new character |
| Shift+F9 | host a new co-op run; the saved one is moved to `save\coop-old-<date>`, not deleted |
| F10 | join: a Steam friend who is hosting, or the address in `multiplayer-join.txt` |
| F11 | joiner: leave. Host: end the session and save the run. Both go back to the main menu |
| F7 | the next figure your partner sees you as: the thief, the second thief, the druid, the druidette, the mage, the zombie, the goblin, the goblin warrior, the skeleton, then the thief again |

F9, F10 and F11 work from the main menu or from inside a single-player game, which the game first saves and
leaves as it does on Quit. F7 works on the main menu and in any game, joined or not (not on the title screen
before the menu, where any key just goes on), and says on screen which figure is chosen; a partner already
joined sees the new one at once.

### Settings

`multiplayer-settings.txt` beside `delver.jar` keeps the player's own settings, one `key=value` a line:

- `figure`: the figure your partner sees you as (`THIEF`, `THIEF2`, `DRUID`, `DRUIDETTE`, `MAGE`, `ZOMBIE`,
  `GOBLIN`, `GOBLIN WARRIOR` or `SKELETON`); F7 changes it.
- `nametags`: `on` (the default) or `off`, whether the other player's name is shown over them.
- `address`: the address last typed into the menu to join.
- `public`: whether the host's run is public on Steam (`on`) or for friends only (`off`, the first time).
- `players` (0.4.0): how many players the host's room and run take, the host among them: 2 to 8, 4 when
  missing; a value outside that is held to it.

All are set from the Multiplayer menu; the file need not be edited by hand.

A key the mod does not know is kept as it is. A game that names its identity file (`DELVERMP_ID_FILE`, as
the test joiner does) keeps its settings in a file named after it: `multiplayer-id-join.txt` goes with
`multiplayer-settings-join.txt`.

### Finding each other

- **Over Steam.** With Steam running, F9 also opens a Steam lobby for the run. A Steam friend presses F10
  to find and join it: no addresses, no port forwarding. If several friends are hosting, F10 joins the
  newest and names the others; F11 then F10 tries the next. The host can invite a friend from the waiting
  room, or from Steam itself once the lobby is up (Shift+Tab for Steam's overlay, then the friends list);
  accepting that invite, or Join Game on the host in Steam's friends list, joins too.
- **By address.** If `multiplayer-join.txt` beside `delver.jar` has an address on its first line (`host` or
  `host:port`), F10 connects there by socket in place of Steam. The host always listens on port 47800 as
  well, for LAN play or a forwarded port.
- **Who may connect over Steam.** The host connects only to a member of its lobby who is a Steam friend,
  or, when it ticked Public, to any member. The joiner joins a friend's lobby, or a public one chosen from
  Find a public game, and talks only to its owner. Packets from anyone else are dropped unread.
- Everything the mod does is written to `multiplayer-log.txt` beside `delver.jar` (the run before it is
  kept as `multiplayer-log-previous.txt`). Send it, with `modloader-log.txt`, when something fails.
  Its lines beginning `measure:` (0.7.0) say every half a minute how well a shared run is running: send it for lag too.

### Co-op runs

- The run is the folder `save\20` and the file `save\game_20.dat` in the host's game folder. The game's
  menus don't list it. Only one run exists at a time.
- The joiner plays in a scratch slot (`save\21`), which is cleared whenever the session ends. Nothing in it
  is ever read back.
- The joiner's character belongs to the run. The joiner's game sends it to the host after every level
  change, within a second or so of a change to its pack, gold, experience or equipment, every ten seconds
  anyway, and on leaving. A player who drops out keeps what the host last received.
- A player who was in the run can rejoin at any time and appears beside the host. (Until 0.7.0, one who joined on the same floor
  after every guest had left was not told of its doors, breakables and corpses: the features had stopped, but the level still
  counted as shared. Now it is sent as a new one: `Main.dropPeer`.) A new player can join
  until the party goes below the camp; after that the host refuses, and the joiner is told why.
- Over Steam a player is their SteamID and is named by their Steam name. Without Steam, a game knows itself
  by a random id and a name in `multiplayer-id.txt` beside `delver.jar`. A player recorded in a run under
  the file id is recognised and carried over to their Steam id.
- When the host stops, quits or closes the window, the run is saved and the joiner goes back to the menu.
  When the joiner drops, the host keeps playing and keeps listening.
- When everyone is down the run is over, and the game deletes the co-op save as it deletes any slot on
  death. A win does the same.
- Every file the mod writes, moves or deletes goes through `SaveGuard`, which allows only `save\20`,
  `save\21`, their `game_N.dat` and `save\coop-old-*`, and refuses everything else.

## Testing without two people

`DELVERMP_TEST` switches on a helper (`Dev.java`) that hosts or joins from the menu, moves the player and
saves pictures; the options are listed at the top of that file. Test games run from a separate copy of the
game in `test\game` (not committed), so the real saves and mods are never touched:

    .\tools\make-test-copy.ps1          makes the copy, or refreshes the mod in it after a change

    tools/run-pair.sh [--fresh | --fresh-coop] "<host options>" "<join options>" [port]

`run-pair.sh` starts a hosting game and, eight seconds later, a joining one, in small windows side by side,
and waits for both to close; give each a `quit=N`. `--fresh` wipes all of the copy's saves; `--fresh-coop` wipes only the
co-op run, so the next run is a new one; with neither, the pair continues the run the last pair saved. Their output is in `test\host.log` and `test\join.log`, where each game says every two seconds where
its player is and where it shows the other. A port of its own lets several pairs run at once. `size=W:H` gives a game a bigger window and `shot=DIR` saves a picture of its screen every two seconds: the Workshop preview is one of those.

    tools/run-pair.sh --fresh "spin,descend=22,quit=60" "apart,walk,quit=50"

The monster test goes down to the first dungeon level, stands both players in a flat stretch of it and puts
a skeleton three tiles past the joiner:

    tools/run-pair.sh --fresh "tough,dungeon,arena,monster,quit=85" "arena,tough,quit=75"

`tools/decoys.sh make` puts decoy saves in slots 0 to 2 of the test copy, `record` notes a checksum of
every file in them, and `check` says whether any has changed since. `run-pair.sh` can also give the joiner
another identity (`--join-id NAME`), kill the joiner's process (`--kill-join N`) and start a second joiner
(`--rejoin N "<options>"`); see the top of the script.

Each feature's own test options are listed at the top of its test class:

| Class | Options | Example |
|-------|---------|---------|
| `MirrorTest` | host `lure=S`, `kill=S`, `onward=S`; joiner `drop=N`, `stray`, `face` | `"tough,dungeon,arena,monster,lure=4,kill=40,onward=55,quit=110" "arena,tough,face,quit=100"` |
| `HazardTest` | host `clear`, `spawn=NAME`, `spawnby=me`, `spawntoward`, `root`, `blast=N` with `blasteffect=TYPE`, `ail=TYPE` (with spawn), `teletrap`; joiner `beside=D` | `"tough,dungeon,arena,clear,spawn=ARCHER,root,quit=85" "arena,tough,quit=75"` |
| `CoopTest` | `stairs=T[:T]`, `upstairs=T[:T]`, `warp=T`, `portal=T`, `firewarp=T`, `down=T[:T]`, `downcount=N`, `revive=T[:T]`, `tease=T[:T]`, `crawl=T[:T]` with `crawlfor=S`, `leave=T`, `coop`, `pausemenu=T[:T]`, host `wayout`, host `layorb=T`, `takeorb=T`, `endgame=T`, host `toending=T`, `talk=T`, `nodoor`, `shake`, `watchnext=T[:T]`, `watchclick=T[:T]`, `watchpad=T[:T]` | `"tough,dungeon,stairs=20:50,down=22,quit=95" "tough,stairs=25,revive=35,quit=88"`; the way out: `"tough,dungeon,wayout,upstairs=10:36:56,layorb=42,endgame=85,quit=125" "tough,upstairs=11:37:57,takeorb=47,endgame=72,quit=135"` |
| `FightTest` | `arm=ITEM`, `fight=T`, `toss=T`, `aim=player`, `reach`, `fightfor=S`, `away=T`, `potion=TYPE`, host `bait=ITEM` | `"tough,dungeon,arena,clear,spawn=SKELETON,quit=80" "arena,tough,arm=Iron sword,fight=6,reach,quit=70"` |
| `LootTest` | `loot` (a scripted run of pickups, drops, races and a level change, in both games) | `"tough,dungeon,arena,clear,loot,quit=185" "arena,tough,loot,quit=175"` |
| `FixturesTest` | `opendoor=T`, `watchdoor=T`, `gate` (with sounds and a linked light), `lock`, `key=T`, `press=T`, `smash=T`, `plate=T` | `"tough,dungeon,arena,clear,opendoor=6,gate,lock,press=24,smash=30,onward=60,quit=95" "arena,tough,watchdoor=3,opendoor=12:21,key=16,press=17,smash=38,plate=46,quit=90"` |
| `SoundTest` (0.5.3) | `sounds` (count the sounds this game starts; one that starts five times or more in a second is logged as "REPEATING", with the code that asked for it), host `eggs=T`, `pad=T:S`; either `break=T+T`, `tread=T`; joiner `puddle=T`; either `chirp=T` (a sound by the other player and one by this player's body) | `--fresh-coop "tough,dungeon,arena,clear,sounds,eggs=3,spawn=ZOMBIE,spawnhp=500,pad=30:8,quit=75" "arena,tough,sounds,tread=5,puddle=14,quit=65"`: no REPEATING line but `torch.mp3` as a level starts, and the same few `trap_activate.mp3` in both games |
| `BurnTest` (0.5.3) | `burns` (log which doors and breakables burn in this game, and with how many flames), host `furniture=T`, `faint`; either `torch=T:N`, `torchdoor`, `beside=T`, `bombkind=NAME`, `handbomb` (it goes off in the hand), `firebomb=T` (with FightTest's `fight=T`, `aim=player`: the attack key lights and throws it, the drop key does not light it) | `--fresh-coop "tough,dungeon,arena,clear,furniture=3,burns,quit=70" "arena,tough,burns,torch=6:2,quit=62"`, then `torch=6:2` on the host instead: the "burning here" lines show the same numbers and counts in both logs, under a second apart by their own clocks |
| `PitTest` (0.5.3) | host `pit=T` (T seconds after both are in a dungeon level, warp to the spider pit); either `pitwatch` (log what moves, comes and goes off), `pitgo=T:X:Y+...` (be put there), `pitwalk=T:X:Y:S` (walk that way for S seconds), `wiring` (list what sets off what in each level). A guest at the pillar: host `tough,dungeon,arena,clear,pit=3,pitwatch,quit=85`, guest `arena,tough,pitwatch,pitgo=3:3.6:10.5+16:9.8:11.36+20:6:3.5,pitwalk=5:2.31:10.5:3,quit=77` |
| `CorpseTest` (0.5.3) | host `corpses=T:N`, `corpseburn`, `corpsequick`, `corpserise=T`; either `corpselog`, `corpsehit=T:D+...`, `corpsehack=T:S` (real swings), `corpsepush=T`, `corpseboom=T`. Host `tough,dungeon,arena,clear,corpses=3:5,corpseburn,corpselog,corpsehit=22:6,corpsepush=26,quit=75`, guest `arena,tough,corpselog,corpsehit=24:5+30:4+33:4+36:4,corpsepush=28,corpseboom=40,quit=67`: the `corpselog` lines of both games should agree |
| `BacksTest` | `backart=DIR`, `backhash`, `look`, `watch`, `shift=T:D`, `shiftturn=A`, `snap=DIR` | `"tough,dungeon,arena,clear,spawn=SKELETON,spawntoward,look,backart=../backart,snap=../snaps,quit=85" "arena,tough,beside=5,look,shift=28:4,snap=../snaps,quit=78"` |
| `Dev` (figures) | `figure=NAME` (`_` for a space), `figurekey=T[:S]`, `mainmenu=T`, `tags=on\|off`; host `plaza` (stands at the edge of an open floor; joiners with `spot=DX:DY` stand in view: the Workshop's party picture, see `workshop\UPLOAD.md`) | `--fresh-coop "tough,dungeon,arena,figure=GOBLIN_WARRIOR,quit=75" "arena,tough,figure=MAGE,figurekey=55,quit=67"` |
| `MenuTest` | `menu=T:STEP+T:STEP...`: at T seconds do STEP, as a player's clicks would. Steps: `mainmenu`, `open`, `pause`, `close`, `address TEXT`, `name TEXT`, `shot NAME` (a picture in `test\menu`), or the text of a button or tick box (`Host a co-op run`, `Join address`, `Your player`, `Next figure`, `Names over heads`, `Leave`, `Back`; in the waiting room `Start the run`, `Remove`, `Close the room`, `Invite a Steam friend`, `Ready`, `Leave the room`). A host given menu steps is not sent F9 either. | `tools/run-test.sh host "size=1280:720,menu=4:mainmenu+6:open+8:Host a co-op run,quit=60" 47805` (started by hand: `run-pair.sh` presses the keys; a joiner given `menu=` steps is not sent F10, so `run-pair.sh --steam "steamself,lobby=invisible,quit=66" "steamself,size=1280:720,menu=6:mainmenu+24:open+25:Join a Steam friend+29:shot friends+30:Join friend 1,quit=46"` shows the friends list with the host in it) |
| `Meter`, `Dev` (0.7.0) | `measure=N` (the `measure:` lines every N seconds, not 30), host `crowd=N[+N...]:T:S` (T seconds after another player is shown, fill the level until N monsters live in it, the next number every S seconds), `unhurt` (this player takes no damage) | four games, from a co-op run already in a dungeon: `tools/run-party.sh --standin "unhurt,measure=10,crowd=50+100+200:22:22,quit=108" "unhurt,spot=2:0,measure=10,quit=95" "unhurt,spot=0:2,measure=10,quit=91" "unhurt,spot=-2:0,measure=10,quit=87"` |
| `MazeTest` (0.7.0) | host `maze=P:T:SIZE:MONSTERS` (T seconds after P other players are there, everyone goes to a maze of SIZE by SIZE tiles with that many skeletons, crates, pots and gold; the same maze every time), every game `mazewalk=apart\|together\|still` (stand in a part of its own, or all in the middle, and walk the passages); `mazewalk=floor:K` in a Custom Game level of floors (stand on floor K, 0 the top one, -1 the lowest, and walk its ramps up and down; Custom Game's built mod goes in `test\game\mods` and `style=maze`, `maze=6`, `floors=8`, `seed=9`, `seedFixed=true`, `start=custom`, a line each, in `test\game\save\delverfloors-menu.txt`, the host has `newrun`, and both are taken out after). `lag=MS[:MORE]` with `standin`: what comes to this game takes that much longer. `connection=on\|off`: the ping panel. `DELVERMP_HOST_JAVA` (`run-test.sh`): more Java options for the host, such as a recording | eight games: host `"party=8,unhurt,measure=10,maze=7:4:101:300,mazewalk=apart,quit=110"`, each of seven guests `"unhurt,measure=10,mazewalk=apart,quit=80"`, with `tools/run-party.sh --standin --fresh-coop --gap 3` |
| `MapMarksTest` (0.5.1) | `mapat=T:T...` (open the whole map as the map key does, for 5 s), `mapshots=DIR` (pictures of the small map before and the whole map after), `mapsay=S`, `mapgo=T:D` (stand about D tiles away, on a tile the player could walk to) | `"tough,dungeon,arena,clear,deep,size=1280:720,mapat=12:22,mapshots=../mapshots2,quit=85" "arena,tough,deep,mapgo=5:16,down=15,size=1280:720,mapat=13:23,mapshots=../mapshots2,quit=80"` |
| `QuickTest` (0.5.1) | `say=T:N[+T:N]`, `sayburst=T:N:K`, `sayhold=T:N:S`, `sayflood=T:N`, `saybad=T`, `barkey=T:N`, `quick=on\|off`, `sayshots=DIR` | `--fresh-coop "face=0,size=960:540,sayshots=../quick,say=6:1+14:2,quit=62" "spot=2:0,face=180,size=960:540,sayshots=../quick,say=9:3+20:9,sayburst=26:4:6,quit=54"` |
| `CoopTest` (stairs, 0.5.1) | `padstairs=T` (Use as a gamepad's button), `sneak=T` (the stairs set off as a trigger does), `stepaway=T`; the old faults by `noopeners`, `nogate`, `nopadhold`. At the camp `stairs=` aims at the button | `--fresh-coop "tough,warp=12,stairs=30,quit=80" "tough,warp=16,stairs=48,quit=74"` |
| Pretend players (`tools/crowd/delvermp/Crowd.java`, 0.7.0) | `tools/run-crowd.sh [--fresh-coop] [--attach] N "<host options>" ["<crowd options>"] [port]`: one real host and N guests that are one small program with no game: they join, take the level, walk about, say where they are, answer pings, send a character and wait at the stairs with the host. Their options are at the top of `Crowd.java` (`walk=apart\|groups:N\|together\|still`, `hit=N`, `shoot=S`, `gap=S`, `load=S`, `socket`, `lag=MS`). A test host takes up to 255 players with `party=N` (set by the script); players' games stay at eight. Output: `test\crowd.log`, whose `crowd:` lines say what the guests saw. They show what the host's processor, memory and upload bear, not whether a guest's game copes or looks right | `tools/run-crowd.sh --fresh-coop 31 "unhurt,maze=31:4:101:300,mazewalk=apart,quit=110" "" 48100`; to play among them: `tools/run-crowd.sh --fresh-coop 15 "unhurt,size=1280:720" "walk=together" 48100` |
| `MenuTest` (a controller, 0.6.2) | step `pad BUTTON` (`up`, `down`, `left`, `right`, `a`, `b`), through the game's own `GamepadManager`; the log says what the window has chosen after each. `padtwice` brings back the press that counted twice in a connected game | two games by `run-test.sh`: down to Multiplayer on the main menu, `a`, and on through the room, `Ready`, `Start the run`, the pause menu and Give gold with nothing but `pad` steps and an `address` |
| `MenuTest` (giving gold, 0.7.0) | the option `gold=N` gives the player N gold as the first level begins; then the steps `pause`, `open`, `Give gold`, `More`, `Give to Ben` | `run-party.sh`, or by hand: a host and two joiners in the waiting room, gold given from host to guest, guest to guest and guest to host |
| `MenuTest` (Escape, 0.5.1) | steps `esc` (`esc N` holds it N frames), `key NAME`, `look`, `options`, `levelup`; the option `noescape` (the old fault); keys are pressed through LWJGL's own buffers (`TestKeys`) | `tools/test-escape.sh [--old] [port]` |
| `NameTagTest` | `tagtour=T`, `tagshots=DIR`, `figurecycle=S` | `--fresh-coop "tough,dungeon,arena,size=960:540,tagtour=4,tagshots=../tagshots,quit=150" "arena,tough,spin,figurecycle=4,at=1000:40,quit=145"` |
| `SaveTest` | `census`, `mark=N:T`, `checkmarks`, `wear=T`, `win=T`, `restart=T`, `guardcheck` | `--fresh-coop "tough,dungeon,arena,clear,loot,census,mark=2:20,quit=185" "arena,tough,loot,census,quit=175"`, then `"census,checkmarks,quit=50" "census,quit=42"` |
| `Toughness`, `Dev` | `toughlog` (host: each monster as it is given its toughness, with its health before and after, the factor and the players; and on each level the host enters, every monster there marked "(before)" if it had its toughness already or "(now)"). Without it the host still logs one line a level: how many monsters had it before and how many got it then | `--fresh-coop "tough,dungeon,arena,clear,spawn=SKELETON,toughlog,quit=80" "arena,tough,arm=Iron sword,fight=6,reach,quit=70"`; a level come back to: `"tough,toughlog,stairs=20:60,upstairs=40,quit=95" "tough,stairs=21:61,upstairs=41,quit=90"` from a run already in a dungeon |
| `Mods`, `Dev` (0.5.0) | `modsoff=A+B` (those mod folders off in this game's memory only, never saved), `modsgone=A+B` (as if not there), `modsoffat=T:A+B` (as modsoff, T seconds after the start), `modsquiet` (a guest does not re-send its mods from the room), `modsgarbage` (joiner: a broken list in its HELLO; host: a broken `MODS`), `protocol=N` (say protocol N, as another version would). `tools/stand-in-mods.sh make` puts six stand-in mods of made-up text in the test copy (`remove` takes them away): StandInArt (only for you), StandInRules and StandInExtra (local), StandInWorkshop and StandInWorkshopNew (Workshop id 1000000001, two versions), StandInCode (a code mod whose `main.txt` starts nothing, with a source file that is not counted) | refused for mods, with the page: `--fresh-coop "modsoff=StandInWorkshopNew+StandInExtra,quit=50" "size=1280:720,modsgone=StandInWorkshop+StandInRules,menu=5:mainmenu+9:open+11:address 127.0.0.1:48722+12:Join address+22:shot mods-joiner-1,quit=30" 48722`; the host's page: `--solo "size=1280:720,modsoff=StandInWorkshopNew,menu=4:mainmenu+8:open+10:Mods+13:shot mods-host-1+14:StandInExtra+16:shot mods-host-2,quit=20" x` |
| `SafeLoadTest`, `Dev` | `gatecheck` (check the gate on a sword, a `java.util.Date`, this player's character and the same with an item said to be a date); `garbage=T:N` (at T, once connected, send N pairs of broken messages: a short monster state and a level of noise) | `--solo --fresh-coop "tough,gatecheck,quit=30" x`; `--fresh-coop "tough,dungeon,arena,garbage=30:3,quit=55" "arena,tough,quit=50"` |

The joiner's log has a "mirror check" line comparing where it draws each monster with where the host has
it.

`tools/big-art.ps1 -Scale 4` puts a stand-in texture mod in the test copy (`test\game\mods\BigArtTest`): the
monster sheets from the copy's own `delver.jar`, each pixel made a square of four. `-Remove` takes it away.

Don't rebuild the mod into the test copy while a test game is running: the game loads classes as it needs
them, and one swapped underneath it hangs with its window open.

## How the code is laid out

`Main` owns the connection (`Link`), the shared level and the other player's position. A `Link` carries
messages and is either a `SocketLink` or a `PacketLink` over a `Carrier` of packets: `SteamCarrier` (Steam
P2P; `Steam` holds the lobby, the search, invites and who is let in) or `StandInCarrier` (tests). `Session` owns the
co-op run: the keys, who hosts and who may join, which save each game plays, and the joiner's character
(with `CoopSave` for where it all lives on disk, `SaveGuard` for every file operation, `Characters` for a
character as the game saves one, and `Identity` for who a game is). Everything else is a
`Feature`: a class of its own that `Main` calls each frame and hands its messages to. A new piece of shared
play is a new `Feature` on the list in `Main`, with message types from a range of its own.

| Feature | Does |
|---------|------|
| `Monsters` (with `RemotePlayer`, `Paths`, `JoinerHash`) | host: knockback, pushes, status effects and teleport traps on the joiner go to the joiner's game; monsters and what they shoot deal with both players |
| `Mirror` (with `Fight`, `Ailments`) | joiner: shows the host's monsters and their status effects, and sends the host what the joiner does to them; whose kill a death was, and the experience for that player |
| `Corpses` (0.5.3) | corpses: the host counts what everyone does to them, and every game shows the same ones, where they lie, burning and burst |
| `Loot` | the items lying in the level are the host's: pickups, drops, gold (the finder's), and gold one player gives another (`giveGold`: `Link.LOOT_PAY` to the host and its answer, `LOOT_GOLD` to the one who gets it) |
| `Fixtures` | doors, buttons, triggers, movers, spikes and breakables are the host's |
| `Echoes` | joiner: the sounds and messages of the host's buttons, triggers, movers and traps, and the lights and emitters a trigger switches |
| `PartyStairs` (with `StairsGate`) | the stairs rule, the way out of the dungeon and the orb; a Use on a button that opens stairs is a Use on the stairs; `StairsGate` is the game's level change screen with one question first (a subclass put in `GameApplication.levelChangeScreen` while a session is on) |
| `Victory` (0.5.3) | one player finishing the game in the ending level finishes it for everyone (`Link.WON`) |
| `MapMarks` | the other players on the small map (an Actor first in the game's HUD stage, drawn in the small map's own coordinates) and on the whole map (an Actor in `MapOverlay`'s stage); no messages of its own |
| `QuickMessages` | quick messages: the quick key and a number, caught as they reach the game's key list (`Use.KeyCatcher`); `Link.SAY` to the host, `Link.SAID` from it; lines and the list are Labels on the game's HUD stage |
| `Figure` (in `Main`) | how the other player looks: the monster they chose (sent as `Link.FIGURE`), with the game's own frames for standing, walking, winding up, attacking and lying |
| `NameTag` (in `Main`) | the other player's name over their head: the game's own `Text`, turned to this game's camera every frame |
| `Menus` | open menus don't stop the game while connected (`Overlay.pausesGame` cleared, and put back when the connection ends); first on the list. While Escape is held over a menu the flag goes back for that frame and `Menus.escapeCheck` (last in `Main`'s frame) runs the world's turn itself |
| `Flight` | things in flight: each game sends what its own side has flying, the other shows a harmless copy; the joiner's arrows that land become drops. The host tells each joiner only of what they could see or hear (`Sight`) |
| `Downed` | knocked down, crawling, revive, out until the next floor; last on the list, so it sees a fall to zero health before the game does. `Ears` (0.5.3) is what an out player hears. An out player's attack goes on to the next player to watch (`nextToWatch`, no message to anyone); the view keeps clear of walls but not of things standing in the level |
| `Backs` (with `ShippedBacks` and `BackPainter`; not on the list: `Main` calls it every frame of the co-op game, joined or not) | monsters seen from behind: a back sheet for each monster sheet (the shipped one, else painted), which way each monster faces, front or back in each game |

`Toughness` (0.4.0) is not on the list either: `Main` calls it every frame the host plays the co-op run, joined
or not, before that frame sends the level or a monster to anyone, and `Mirror` asks it about a monster that
appeared earlier in the same frame before sending it. It is the one answer to how much tougher monsters are
for the number of players (`Toughness.factor`, from `PER_PLAYER`), gives each monster that once, and works
out what a monster is worth (`Fight` sends a joiner that, and adds what the game did not give for the host's
player's kill). A host setting for it would go there.

`Mods` (0.5.0) is the mod check: it looks at every mod folder once a start (what counts, its id, name and
hash), gives this game's list (`Mods.counted`), compares lists, switches a mod the game's own way, and says
when a switch waits for a restart. `Session` sends and checks the lists (the end of `HELLO`, and `Link.MODS`
before the host's answer), `Steam` puts the host's in its lobby, `CoopSave` keeps the run's, and `Menu` shows
the Mods page.

`Meter` (0.7.0) measures how well a shared run is running and changes nothing in it: `Main` calls it at the start and
end of its frame, the host and each joiner ask each other for a round trip once a second (`Link.PING`, `Link.PONG`),
and the log gets the `measure:` lines. The class comment says what each number is. `Squeezer` compresses a message once
for all the `PacketLink`s it goes to, so an array must not be changed between sending it to one player and the next.
`Readout` (a `Feature`) shows the ping panel from `Meter`'s numbers.

`Sight` (0.7.0, host) says how near each joiner is to a place: near (18 tiles), in the distance (as far as the level is drawn,
and 3 tiles more) or far. Three things go by it: `Updates`, below; the other joiners' positions (`Main.relayPosition`: all
twenty a second near, one in three in the distance, two a second far off, for the maps and for who is in the level); and
things in flight (`Flight`), told only to those who could see them, which in a level of floors means near, or on the same
floor. A thing that flies into a joiner's sight is sent to them then, and one that leaves it ends for them. The host's own
position still goes to everyone twenty times a second: how evenly it comes is how a guest's game measures the connection.

`Updates` (0.7.0) decides what each joiner is told of the level's monsters (`Mirror`), fixtures (`Fixtures`) and items
(`Loot`): each of them hands it every thing as it is now, twenty times a second, and it sends each player the near ones that
changed (18 tiles) and those again about once a second; what changed further off, up to 3 tiles past what the level draws,
four times a second; and the whole list every five seconds, or up to twenty where there are more than 500 things. In a level
of floors a tile up or down counts as three along, so a few floors off is in the distance. A player who is out is near whatever is near anyone, as they may be watching anyone. The messages are `Shorthand`'s.

`Shorthand` (0.7.0) is how the host tells of everything that changes all the time: monsters, fixtures, items and where the
players are. Each thing has a number and a row of whole numbers (a place in 512ths of a tile, an angle in 1024ths of a turn).
The host keeps what it last told each joiner of each thing, and sends only the steps from that: which numbers changed, and by
how much, most in one byte. The joiner's game keeps the same, so both always go on from the same word. A thing in the whole
list that is as it was takes two bytes. The messages go round a count: a joiner that misses one takes nothing more and asks to
be told everything afresh (`MIRROR_ASK`, `FIX_ASK` and `LOOT_ASK` with number 0, an empty `PLACES`).

`Main.sendPlaces` puts where everyone is in one message to each guest (`Link.PLACES`, 12), all whose word came since the last
frame; before, each player's went to each other in a message of its own. READY and DOWNED, which each game says once a second
whether or not anything changed, are passed on when they say something new, and otherwise every five seconds.

No older version. Since protocol 7 (0.7.0) nothing in the mod understands another version's messages, and none needs to: a
change to what is said raises `Session.PROTOCOL`, and games that differ in it do not play together. What stays is that they are
told so (a Steam lobby says its number; by address the host answers in words; try it with `protocol=6`). Runs saved by older
versions are still read, and the launch line and setup program from before 0.6.2 still work.

Shared helpers: `Use` (the player's Use press, seen and taken before the game acts on it), `Ids` (numbers
both games know a level's entities by), `EntityBytes` (one entity as the game would save it), `SafeLoad`
(the gate on every class named in what the other game sends; below), `Settings`
(the player's own settings file) and `MenuLine` (a line of text for the player, on the main menu as well as
in a game).

`Menu` is the Multiplayer button and its window. It changes no game class: every frame it looks for the
game's main menu (its row of buttons, a private field read by name) and for the game's pause menu on top of
the overlay stack, and adds its button to the table the game built, again each time the game rebuilds it.
The window is a subclass of the game's own `WindowOverlay`, shown the way the game shows its Options: on the
main menu inside the game's `OverlayWrapperScreen`, in a game pushed on the overlay stack. The game's skin
has no text field, so the two fields use one made from the skin's font and button art. A choice that starts
or ends a session closes the menus first and is carried out a frame or two later, from the main menu or the
game, exactly as the key would do it (`Session.hostKey`, `Session.join`, `Session.stopKey`).

The waiting room is `Session`'s (states `ROOM` for the host, `IN_ROOM` for the joiner), shown by `Menu`. Opening
it listens and makes the Steam lobby as hosting does, and reads the saved run's records (who is in it, whether
it has gone below the camp) to let a joiner in by the same rules as a run being played. Instead of
WELCOME, a room answers with `Link.ROOM`, and the two games send each other `ROOM` while the room is open (the
host: its name, figure, the run, whether the joiner is ready and in the run; the joiner: ready, figure). Start
does what F9 does without ending what the room has (the listening, the lobby, the joiner's connection) and
sends the joiner WELCOME at that moment, with their character if the run has one, so both games load
together. Invites use the lobby invite of the game's Steam library, which has no overlay invite dialog; a test
game never sends one.

Public games: the host's lobby data says `open` = `1` when it ticked Public (`Settings.PUBLIC`, changed at
once while the lobby is up) and `stage` = `room` or `run`; its `host` is the Steam name (in a test game
"Ava", or `hostname=NAME`). The Steam lobby itself has been of type Public since 0.3.0 (it was the mod that
listed only friends'), so nothing about it changes. `Steam.publicHosting` lists the open lobbies; a stranger's
is named by its lobby data, as Steam knows no name for someone who is not a friend until it has met them.
`Steam.joinOpenLobby` enters one and lets a stranger's lobby through only if it still says it is open; an
invite or Steam's Join Game still joins only a friend's. A host whose lobby is open accepts a P2P session from
any member of its lobby.

`SafeLoad` is how a game takes what the other sends. The game's loaders (its Kryo for levels and entities,
its JSON for a character) make whatever class the bytes name, with that class's own constructor, before
anything else looks at it: fine for the game's own files, not for bytes from another game. So each class
named passes a gate: the game's own (`com.interrupt`), libGDX's maths, `Color` and the top-level collections
of `com.badlogic.gdx.utils`, a short list of Java's own (boxed numbers, `String`, the plain collections), and
another installed mod's class only if it is a kind of the game's `Entity`; nothing else. For Kryo the gate is
a class loader set on the game's Kryo for the time of one read, under the game's own Kryo lock (this Kryo
finds a class named in the bytes with `Class.forName` through its class loader; registered classes go by
number, and classes met before in the game's own files are kept and not looked up again). A level is read in
the current format only: the game falls back to the old format's reader, a second Kryo the gate does not
watch. A character's JSON is first parsed as plain JSON, which makes nothing, and every `class` in it
checked; the joiner checks the character the host welcomes it with before writing it into its scratch
save, since the game reads that save with its own loader, ungated. `Main` deals with each message on its
own: one that cannot be read is dropped with a line in the log (before, it stayed in the mail and failed
every frame until the mod gave up on everything), and 50 in a minute close the connection.

The shipped back sheets are in `mod\DelverMultiplayer\backs`, which goes with the mod into the test copy and
the Workshop upload: `back_<sheet>.png` for each of the game's sheets `<sheet>.png` (the same size and cells,
complete: a copy of the front where nothing changes) and `backs.txt`, a line `<sheet> <width> <height> <crc>`
for each. The crc (8 hex digits) is the CRC-32 of the front's pixels, rows from the top, each as the bytes R,
G, B, A, with a pixel of alpha 0 as four zeros. `ShippedBacks` finds the mod's folder as the parent of the
`java` folder its classes were loaded from (the code mod loader puts that folder on the class path), so it
works from the game's `mods` folder and from a Workshop folder alike. It logs once a sheet whether its back
was shipped or painted, and why; the test option `backhash` logs each sheet's line for `backs.txt`.
The sheets are derived from the game's own monster sprites: they are the one piece of art in the mod that
comes from the game's, and they are in this repository. The scripts and the image model that made them are
not (they live outside it); a monster or frame they did not cover keeps the painter's back in the sheet.

## Found along the way

- A black and magenta screen (0.5.2). The game's options name the filter the finished picture is drawn through
  (`postProcessFilter`, used while `enablePostProcessing` is on). For a shader whose files it cannot find,
  `ShaderManager.loadShader` returns a stand-in that paints magenta, so asking the game for a missing shader
  never answers "none". Delver HD's setup writes `post_filter_HD` into `options.txt`; with Delver HD off or
  gone, the whole picture (the level behind the main menu, and every level) goes through the stand-in. It is
  the game's own behaviour and needs no mod of ours, but our players meet it. `LostFilter` looks once at the
  start: if the filter's files are in no mod that is on, it sets the filter to none in memory, the way the
  game's Options menu does for "Off" (`enablePostProcessing` stays on only for FXAA), and leaves `options.txt`
  alone. Tested on the main menu with and without FXAA, in a connected pair, with Delver HD's shader files
  present (left alone), and with plain options (silent). The test copy's options had no post-processing, so
  no earlier test could show it.
- Found after the first game between two PCs (0.5.1):
  - The camp's stairs down are opened by a `ButtonDecal` beside them that names the stairs' id, and
    `Stairs.onTrigger` changes level at once. A Use there lands on the button, never on the stairs, so the stairs
    rule did not see it and the host's game went down alone. The owner's log of that game says "changed level
    without the party" at every descent: from the camp by this button, and in the dungeon by the Use key fault
    below.
  - The game's `ignoreStairs` does not stop `Stairs.use`. Nearly every change of level goes through
    `GameApplication.levelChangeScreen` (a public field, read each time), so a subclass there can refuse one. By
    then the game has put the level aside (`GameScreen.hide`: the music stops and the level's passing effects are
    cleared), so a refusal leaves torches without flames until the next level. A warp without a loading screen,
    the way out with the orb and the stairs up out of a warped-to level do not use that screen.
  - The gamepad library reads the pad in a task of its own at the start of the frame, before or after the mod's
    frame, so a gamepad's Use needs the same holding back as the key's (`ControllerState.buttonEvents`). Not under a
    menu (0.6.2): the pad's select reaches the menu at once, and a Use held back presses the same button again next frame.
  - The game's windows keep what a controller has chosen as a place in `buttonOrder`, and take it from there on a press
    without looking whether the list still has that many: a window whose pages change must set it itself (0.6.2). The main
    menu has a list of its own (`BaseScreen.gamepadEntries`), private, made again with its buttons.
  - A libGDX `Array`'s iterator cannot be used nested: a loop over a level's entities that calls into another
    such loop throws. Use index loops.
  - The game's Escape check (`GameManager.tick`) looks at whether Escape is held, every tick: it opens the pause
    menu when no menu is up and closes the menu on top when one is. It only works because a menu stops that tick.
    With `Menus` keeping the tick going it closed the pause menu it had just opened. The same tick runs Steam's
    callbacks, so the mod's stand-in turn runs them too. The main menu quits Delver on Escape without asking. A
    knocked-down player gets no Escape, map or inventory, because the game skips them for a dead player.
  - The small map is drawn by `GlRenderer.drawUI` with nothing to hook: 20 tiles across, centred on the player,
    top right, `175 * Options.uiSize * Game.getDynamicUiScale()` in size. The game draws its HUD stage (`Game.ui`,
    public) right after it and clears that stage when it rebuilds the HUD, so an Actor of the mod's is put back
    each frame if missing. The whole map is `MapOverlay`: its stage, the level's picture `mapImage` and the
    player's arrow `markerImage` (item sprite 62) are read by reflection. The picture is 4 pixels a tile, only
    seen tiles filled in, tile y running down the screen. `renderer.showMap` is unused.
  - The game's skin font is a pixel font of 11-pixel lines with colour markup on (`[#RRGGBB]...[]`), so `[` in a
    player's name is doubled before it is shown in a Label.
  - A key press can be caught, and kept from the game, as `GameInput.keyDown` adds it to `keyEvents`
    (`Use.HeldKeys.add`). A key already down is not added again, so a held key is one press.
- A key press reaches the game after the mod's frame (libGDX runs posted runnables, then the window's input, then
  the game's render) and the game's tick acts on it and clears it (`GameInput.tick`) in the same frame, so the
  mod's frame never sees a key press. Found only in the first game between two PCs (0.5.0): every test had put
  its Use press straight into the game's key list from inside the mod's frame. `Use` now holds a Use key press
  back (the game's `keyEvents` list is swapped for a libGDX `IntArray` that holds it) until the mod's next
  frame, and the tests press keys through the game's own `keyDown` after the frame (`Use.pressAsAKey`). A mouse
  press is worked out at the end of the game's tick, so the mod's next frame sees it.
- The game plays a monster's sounds from its own tick, and starts a level's music in its own change of level
  (`Level.initAudio`): neither runs in a joiner's game, whose copies never tick and whose level comes from
  the host (0.5.1: `Voices`, and `initAudio` after the host's level is taken).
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
  Setting `isDead` with an animation that never ends is how a player is knocked down without the run
  ending. The game still runs the player's physics, so crawling is the game's own movement keys turned into
  a slow speed. An out player's camera is the same animation's offset, moved every frame to behind the
  other player. `Entity.isSolid = false` hides the body from collisions and triggers and `Player.inEditor`
  stops pickups and touches; both are saved with a player, so they are put back before any save.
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
- The game saves nothing when its window is closed; only a level change, Quit and death save. The mod saves
  the host's co-op run on a window close.
- A player saved while lying down would load lying down for good. A downed character is written as a revive
  would leave it: standing, with a quarter of its health.
- The game reads and writes whichever slot number its loading screen was given, and its menus know only
  slots 0 to 2 (the editor uses 3). Two more numbers gave co-op saves of its own without changing anything
  in the game.
- A first game starts in the wilderness (level -1). Its way down leads to the camp (level 0), which sends a
  first-time player straight on to a short level named "???"; the dungeon starts at level 1.
- Tests of the co-op save on the combined mod, 2026-12-12, with decoy saves in slots 0 to 2 whose nine files
  were byte-identical after every run:
  - `SaveGuard` was asked for 24 operations on the game's own slots, the options and paths climbing out
    with `..`; it refused all 24. A junction planted in the scratch slot, pointing outside the save folder,
    was removed without anything behind it being touched.
  - A new run, hosted and joined from the main menu: the joiner got a new character. A new player was let
    in while the host was at camp level, and one with another identity was refused once the run was in
    Dungeon 2.
  - A run taken to Dungeon 2 with loot picked up, both games closed, then continued: the host was back in
    Dungeon 2 with the same door open, the same crate gone and the same 73 items lying there; the joiner
    got back its level, experience, health, gold and all 14 items.
  - The joiner's process killed mid-run after putting on armour and losing health: on rejoining it had the
    armour on, the weapon in hand and the health it had.
  - Shift+F9 moved the run, with the joiner's character in it, to `save\coop-old-<date>`.
  - Everyone down: the co-op save and the scratch slot were gone, and nothing else.
  - The fight, loot, and stairs-and-revive tests still passed.
  - From the agent's own runs, not repeated on the combined mod: F9 and F10 from inside a single-player
    game (that slot was saved once, on leaving, and never again), a win, the host's F11, and going on
    after everyone is down.
- Tests of what each game takes from the other, 2026-12-13, two games on one PC, no exceptions but the
  ones the tests cause:
  - The gate on normal play: the loot test's whole script (items both ways, a level change; both games
    agree on 68 items, 15 given, 0 refused) and the stairs, revive and fight tests. Every class named by
    name in what came over was one of the game's own (items, spells, drawables, tiles, triggers, doors and
    the like); nothing was refused.
  - The gate on what does not belong (`gatecheck`): a sword went through; a `java.util.Date` written as an
    entity was refused; this player's own character went through; the same character with one item said to
    be a `java.util.Date` was refused before the game's reader saw it.
  - Broken messages (`garbage`): three short monster states and three levels of noise sent to the joiner.
    Each was dropped with a line in the log ("could not be read"; the level: "it could not be read"), and
    both games went on to the end.
  - The waiting room again, by socket: room, Ready, Start, both in the camp.
  - Public games: by socket, the host ticked and unticked Public in its room (both drawn, the setting kept),
    the joiner opened Find a public game (Steam off: it says so) and then joined by address, Ready, Start,
    both in the camp. One short Steam-on run: the host made a Public-type lobby with Public ticked; the
    other game's Find a public game listed it, waiting, under the host's name, with a Join button; it was
    not pressed (one account cannot be both players).
  - Not tested: a stranger joining a public run (needs a second Steam account); a class from another
    installed mod (none was installed); 50 unreadable messages closing
    the connection (every message type the mod reads checks its own length, so none could be made to fail
    there: that check is a backstop); a sender that makes the game use huge memory (not guarded against);
    Steam lobbies with a stranger in them.
- The Steam library in the game's jar is steamworks4j 1.6.0 (2016): lobbies, the friends list and the
  older P2P calls, but no overlay invite dialog and no way to tell which friends are playing Delver. It
  does have `inviteUserToLobby` and the friends' online state, which the waiting room's invite list uses.
- Tests of the waiting room, 2026-12-13, two games on one PC by socket (Steam off), no exceptions in the
  final runs:
  - A new run: the host opened the room, the joiner joined by address and their window opened on the room
    by itself; the joiner ticked Ready, the host pressed Start, and both games loaded the camp together with
    the joiner beside the host. Pictures of both windows, before and after Ready.
  - The saved run: the joiner was known as a player in it ("Your character from this run is kept") and got
    their character back on Start.
  - Remove: the joiner was told, and their second try was refused ("removed from this waiting room").
  - Leave the room, then join again: let in again. Close the room with the joiner in it: they were told.
  - The joiner changed figure in the room; the host's room showed the new one.
  - F9 still hosts at once: the stairs-and-revive test passed. Decoy saves unchanged.
  - Found while testing: after the joiner left, the host's room read one more message from a player who was
    gone; the error that followed stopped the host listening. Fixed before the runs above.
  - Not tested: the invite list and invites (they need Steam and a real friend, and a test game never sends
    one); joining a room over Steam; opening the room from the pause menu of a game being played.
- A level is 0.8 to 2 MB as the game saves it and about a ninth of that deflated, in a few milliseconds.
  Over packets, large messages are sent deflated, in packets of at most 64 KB.
- What a run costs, measured on 2026-12-28 (`Meter`): four games on one PC over the stand-in, all standing still in one
  Dungeon 1 and taking no damage, a host with 26, 50, 100 and 200 monsters. The host drew 60 frames a second throughout
  and its thread was at most 26% busy, so the processor was not the limit. It sent about 6, 18, 27 and 42 KB a second to
  each guest in the ten seconds after each crowd appeared (26: standing still), and less once the monsters settled; since
  `Updates`, about 3, 11, 19 and 31. The host's memory used up fell from 9 to 18 MB a second to 1 to 5 when each message was
  compressed once and buffers were used again.
- A party that splits up, measured the same day (`MazeTest`): eight games, everyone walking about in a part of their own of a
  maze of 101 by 101 tiles with 300 monsters and some 700 other things. Every game drew 60 frames a second, before and after,
  with the host's thread about a fifth busy. What was not good, and is since 0.7.0:
  - The host stood still for 2.3 and then 8 seconds after its own loading. The game finds which places in a level are one by
    comparing each with every other, and the mod had it do that once more for each player (`Pathfinding.InitForLevel`; a
    recording showed nearly all of the time there). Everyone's `Paths` now uses the first one, and both stops are gone. What is left is
    the game's own once, about a second and a half on a level of this size, in every game, as in single player.
  - The host sent about 400 KB a second, 57 to each guest, most of it monsters nobody near could see. By distance
    (`Updates`), and with small messages compressed too (from 160 bytes, once 1024): about 100, and 14. With all eight in the
    middle of the maze: 175 before, 90 after.
  - With a made-up delay (round trips of 90, 200 and 500 ms) the frames, and the lists the games compare, stayed as they were.
- The same party on eight floors of a Custom Game Layered Maze (`mazewalk=floor:K`; 8 floors in its menu, 16 thin layers on a
  map of 272 by 272 tiles, 299 monsters, about 1,370 items and 950 fixtures), walking up and down its ramps the whole time:
  - Every game had every monster, item and fixture the host had, through some 1,700 changes of floor by the guests.
  - It showed what the flat maze could not. Such a level is drawn 32 tiles far and is 68 wide, and everything above and
    below counted as near, so the host sent about 500 KB a second, up to 90 to each guest. With height counted and the
    distance told less often: about 185, and 27. Three players, at the top, in the middle and at the bottom: 110, then 43.
    With everything in `Shorthand` the eight games' 185 became 40 to 43, some 5 to each guest.
  - 60 frames a second in all eight games once everyone was in, with the host's thread about two thirds busy (a fifth in the
    flat maze): there is less room here for more players. Where the PC itself was at 100% all the games stuttered.
  - As each guest comes in, the host stands still for a fifth to half a second: it packs the whole level (15 MB, 1.3 sent)
    for that guest. That is not changed.
  Not measured: players who fight, more than one PC, Steam.
- Parties past eight, measured on 2026-12-29 with pretend players (`tools/run-crowd.sh`), everyone walking about in a part of
  their own, 300 monsters. Seven of them cost the host what seven real games do in the same maze (busy 18 to 21% against 21 to
  23%; it sent 78 KB a second against 92 then, as they stand further into the corners). "Busy" is the host's thread, and what it sends is
  for all guests together, compressed:

  | Players | Flat maze (101 by 101) | Layered maze (16 thin floors) |
  |---|---|---|
  | 8 | 60 frames, 22% busy, 14 KB a second (57) | 60 frames, 41% busy, 36 KB a second (120) |
  | 16 | 60 frames, 22% busy, 41 KB (150) | 60 frames, 46% busy, 81 KB (300) |
  | 32 | 60 frames, 29% busy, 104 KB (410) | 58 to 60 frames, 54 to 62% busy, 220 KB (770) |
  | 64 | 60 frames, 37% busy, 290 KB (1.1 MB) | 57 to 60 frames, 67 to 75% busy, 590 KB (2.1 MB) |

  In brackets, what was sent before anything was told in `Shorthand` (the monsters alone made it 35, 97, 270 and 800 in the flat
  maze, 71, 180, 470 and 1,400 in the layered one). Each time one is told of, a monster takes 4 to 7 bytes, a fixture or an
  item 2 to 3 and another player 5 to 8. For each guest that is 2 to 4 KB a second in the flat maze and 5 to 9 in the
  layered one. Of 64 players' traffic in the layered maze, before compression, 375 of some 720 KB a second are monsters, 150
  what is in flight, 83 the other players' places (460 before), 30 to 80 items and 25 fixtures (400 before). The PC was in
  use at times during the runs with 32 and 64 in the layered maze: one stop of half a second with 64.
  Before the two changes below, the same day: 32 took 780 KB in the flat maze, and in the layered one 45 to 50 frames, a
  quarter of the time spent on cleaning up memory, and 1.2 MB; 64 took 50 to 57 frames, 80% busy and 2.7 MB in the flat one,
  and ran out of memory in the layered one (given 3 GB: 44 frames, 95% busy, 4.2 MB).

  - Memory was the first wall in a big level: every player had a copy of the map of ways (`Paths`), some 14 MB each on the
    layered maze (24 players: 595,000 `PathNode`s), and the game is given 884 MB. Now there is one (24,790), and a player's own
    part is how many steps away each of some hundred places is. The steps are the ones the game itself would write
    (`pathcheck`: the same on every place, every five seconds for eight players), counted in 0.01 ms where its way takes 1.4.
    With one map, a way a lift has shut should now be shut for the monsters after a guest too, not only for the host's (read
    in the code, not tried).
  - What was sent grew with the square of the party: everyone's place and everything in flight went to everyone. By distance
    (`Sight`), of 64 players' traffic in the layered maze places fell from 1,600 to 460 KB a second and things in flight from
    some 2,000 to 150 (before compression). What was left was mostly monsters (`Shorthand`, above).
  - With `shoot=3`, each pretend player shooting an arrow every three seconds, every arrow anyone was shown was told of from
    its beginning to its end. The exception was a run in which the PC held the pretend players up for four seconds.
  - A long run used to fill the memory: the game's list of spare vectors (`CachePools.vector3Pool`) takes back many of them
    twice and only grows, by 150 MB in three minutes with 32 players. `Main.emptySpares` empties it when it is long. After
    that the memory in use stayed level for four minutes with 64.
  - Nobody was lost and no monster was missing or left over in any guest's list, in every run that had memory enough.
- One Steam account cannot test Steam play with itself. A second game on the same account found the first
  one's lobby in a search and entered it (the member count stayed 1), and the join began; then each packet
  sent to one's own SteamID arrived in only one of the two games, not predictably which, and the connection
  broke.
- With Steam on, the game is told of every subscribed Workshop mod. Test games with Steam on switch them all
  off in the test copy's mod list first, stand still, and never send an invite.
- Tests of the Steam transport on the combined mod, 2026-12-12:
  - Over the socket: the fight test.
  - Over the stand-in for Steam's packets (64 KB packets, a fifth of all sends refused): the loot run to
    Dungeon 2, then the run continued and the joiner's character back; 6.6 MB of messages went as 1.2 MB of
    packets, 749 sends refused and sent again.
  - Over the stand-in: stairs, downed and revive; and the joiner's process killed, which the host noticed
    at once, keeping the character.
  - With real Steam, one game standing still: Steam started, the friends list was read, a lobby was made
    with its data and left when the session ended; no Workshop mod was in use and no invite was sent.
  - From the agent's own runs, not repeated: a peer that goes silent (given up after 30 seconds), and a
    stranger's packets dropped unread.
  - Not proven until two people try it: a P2P session between two SteamIDs, the friend-and-member check
    against a real second player, invites and Join Game, starting the game from an invite, and how fast
    Steam's relay is.
- The game keeps no record of who hurt a monster: every death gives its experience and a kill to the one
  player of the game it happens in. So the joiner's hits are known exactly (they arrive as messages), and
  the host's game works out its own player's from each monster's health, frame by frame: a loss the joiner
  did not send is the host's player's, unless the joiner hurt the monster last and the host's player was
  not attacking just then. A host swinging at nothing while the joiner's poison finishes a monster gets
  that kill.
- Tests of experience per player, 2026-12-12 (a skeleton worth 4 experience, both players starting at 0):
  - The joiner killed it: joiner 4 and one kill, host 0 and no kill.
  - The host killed it: host 4 and one kill, joiner 0 and no kill.
  - A skeleton with 60 health, the joiner hit it four times and stopped, the host finished it: the host's.
  - The same with the host first and the joiner finishing: the joiner's.
  - A fire wand's hit that killed outright: the joiner's.
  - Not reached in a test: a monster finished by burning or poison alone, or by a trap.
- Tests of the revive rules on the combined mod, 2026-12-12:
  - One player knocked down three times: 16, 14 and 12 seconds allowed. Crawling with the move key held:
    1.49 tiles in 2.97 seconds, seen moving in the other game. A revive let go after 1.2 seconds started
    over, with the countdown stopped at 10.25 s meanwhile and running again after. Full revives took 3.02
    seconds and left 50 of 200 health.
  - A ninth knock-down allowed 4 seconds. Out of time, the joiner was hidden in the host's game and watched
    from 1.3 tiles behind the host, who was fighting a skeleton that ignored the joiner's body.
  - The joiner out: the host took the stairs alone and the joiner stood beside them on Dungeon 2 with 50
    health; monsters, items and fixtures matched on the new floor.
  - The host out: the stairs the joiner stood at took the party, and the host was back beside them; the
    host's saved character had none of the down state in it.
  - One out and one knocked down, and both knocked down: the run ended in both games and only the co-op
    save was deleted.
  - The stairs stayed shut while a player was knocked down. The fight, loot and continue checks still
    passed.
  - From the agent's own runs, not repeated: the partner leaving while a player is knocked down or out, and
    a character sent while down coming back standing on rejoining.
  - Not tried: a host who is out going through a warp, crawling with a gamepad, attacking while reviving,
    and real network delay (a gap over 0.4 s between revive messages lets the countdown run for a moment).
- The game's sprite animations can already pick a frame by where the camera is (`SpriteAnimation.directions`,
  with mirrored frames for the far side), and a monster knows which way it faces, but no monster in the
  game has art for more than its front.
- The other player's figure, 2026-12-12: with the joiner fighting through the game's own input, the host's
  game showed them standing, winding up (the first attack frame) and attacking, once for each attack, and
  walking while their position changed; a knocked-down partner was shown with the thief's lying frame. Seen
  in screenshots for the attack; the lying frame only in the log.
- Which way a monster faces: the game keeps `Monster.rotation` only as a sprite direction. It is turned
  towards where the monster moves, snaps to the same angle whenever it stands still, and is left alone while
  it winds up or is stunned, so it can't say which way a monster faces. The mod uses the player the monster
  goes for, else the spot it walks to (`targetx`, `targety`), else the way it last went, turned at 540
  degrees a second.
- The game builds every sprite sheet again at each level change (new atlases and textures), so the back
  sheets are made again too, a sheet at a time, after each level loads. Reading and laying out a sheet is
  done on another thread; only making the texture is on the game's: at most 4 ms a sheet, with sheets 4
  times the size. The game's own `TextureAtlas` reads a sheet a pixel at a time and is slow on big sheets.
- Monsters seen from behind, 2026-12-12, two games on one PC: a skeleton going for the joiner showed its
  back in the host's game and its front in the joiner's at the same moment, and the reverse; it walked,
  attacked and was hurt in back view with the game's frame numbers; it turned once when the player it went
  for stepped away, in both games, without going back; its fall and its bones kept the front art. With a
  stand-in texture mod at 4 times the size, the back sheets were made from the bigger art. Zombies wandering
  out of sight turn often, and so change view often (about every 5 seconds), because they do turn that often. On the merged build the
  fight, stairs-and-revive and loot tests passed again (loot: 90 of 90 items matched) with no exceptions.
- The Workshop setup was tested against a stand-in Steam library (install, repair after an update, uninstall, a locked
  or read-only jar, a jar Delver HD patched; since 0.6.2 also the new loader's way in, with a stand-in for its jar:
  scenario 12 of `test-setup.ps1`).
- The game's in-world text (`Text`, drawn as `DrawableText`) is laid flat in the plane its rotation gives it,
  not turned to the camera: from behind its letters read mirrored. Turning it to the camera every frame
  (rotation z from the camera's x and z, which are the world's x and y) keeps it readable from every side.
  `Text` sets `isDynamic` off, which the game reads as "never moves": no physics runs for it, and the level's
  own adding files it with the static entities, kept by place, so the tag goes straight into the level's
  non-collidable list and is moved by hand. The game's text has no fallback letter: a character its font
  lacks would stop the drawing with an error, so a name is cut down to the font's letters first.
- The main menu shows none of the game's messages (`Game.ShowMessage` needs a game); a label on the menu's
  own stage shows the F7 line there. The title screen before the menu takes any key as "go on" and has no
  stage of its own to show it on.
- Tests of the figure choice and the name tag, 2026-12-13, each a pair of games on one PC, no exceptions in
  either log:
  - The host chose the goblin warrior and the joiner the mage: each game's log named the other's choice
    and its frames ("the game's MAGE (entities_dungeon): standing 128, walking 128 to 131, attacking 132 to
    138, lying 145"; the goblin warrior from `entities_sewer`, 32 to 46).
  - F7 pressed by the test helper every 9 seconds in a run: the other game's stand-in took each new figure
    the frame it arrived. On the main menu, three presses went on through the list and showed the line; the
    choice was there in the next run without `figure=`.
  - The partner's back with a goblin warrior: 15 changes between front and back, the back from
    `entities_sewer`'s back sheet; changed by F7 to the skeleton while being watched, the back came from
    `entities_undead`'s.
  - Name tag pictures from 2 to 6 tiles and from many sides, with all nine figures: the name read the right
    way round in every one, centred over the head (0.77 to 0.93 tiles above the figure's middle). Before
    the tag grew with distance it was a few pixels high at 6 tiles in a 960 by 540 window. `nametags=off`
    showed none.
  - The monster back test, the fight test and the stairs, down and revive test passed again; the decoy
    saves were unchanged.
- Things in flight, found while building `Flight`:
  - An arrow is an item (`Missile`), and a thrown potion becomes a `Bomb` the moment it is thrown hard
    enough, then counts down or goes off at once against a monster. A lit `FusedBomb` lies counting down.
    Spells are `Projectile`s. None of these are saved while flying except as items, and `Loot` already left
    moving arrows and lit bombs alone.
  - The game's loop skips an entity whose `skipTick` is set, once, and clears the flag: a copy is held by
    setting it every frame. `persists = false` keeps a copy out of saves, out of the level sent to the
    joiner, and out of `Loot` (which shares only items that persist).
  - An explosion goes off on its first tick, in the same pass of the game's loop that made it, so nothing
    sees it before it is over. What it leaves is a `DynamicLight` with a halo three times the size, which
    nothing else in the game makes; that is how an explosion no flight ended in is noticed.
  - Running a burst or a bomb with the level's spatial hash swapped for an empty one makes it find nobody:
    no damage, push or effect, while its particles, light, sound and shake are the game's own. A bomb's
    blast is a second `Explosion` left in the level to go off on its next tick; it is made harmless too.
  - A copy's ending can itself leave an explosion light, which the showing game would take for one of its
    own and send back: lights where a copy ended in the last second are not sent.
  - A potion goes off when hit, pushed or walked into. In the joiner's game a copy of one of the host's
    potions caught in the joiner's explosion went off, `Loot` put it back (the host's has not gone off),
    and the bomb it had made set it off again: about sixty times in one test, each blast hurting the
    monster beside it and reported to the host as the joiner's hits. Now the bomb is taken away when the
    potion is put back, and neither it nor its light is sent.
  - The joiner's arrows that missed were taken away by `Loot` when they landed: they were not in the pack
    the frame before, so they looked like something the joiner's game made by itself.
- Tests of things in flight, 2026-12-13, each a pair of games on one PC, no exceptions in either log:
  - A rooted archer shooting at the joiner: 507 arrows shown in the joiner's game, each ending where the
    host's did; 35 hits still reached the joiner as before. A picture from the joiner shows one in the air
    in front of the archer.
  - The joiner's bow at a skeleton: every arrow shown in the host's game for its flight; the hits landed
    on the host's skeleton as before. Arrows aimed past the host (players can't hurt each other with them): 6 came to
    rest, 5 went into the host's level as drops and 1 went out of play in the joiner's game first, as it
    would alone. A settling arrow that crept about was sent once, not again and again.
  - The joiner's missile wand: 9 magic missiles shown and burst in the host's game; the skeleton went from
    12 to -1 in exactly the 9 hits the joiner's game reported, so the copies' bursts hurt nothing.
  - The joiner's poison potions: 8 bombs shown in the host's game and gone off there harmlessly; the host
    lost no health; no explosion sent back.
  - A host's potion laid behind a rooted skeleton: caught twice by the joiner's blasts in the joiner's game;
    each time the bomb it made was taken away, nothing went off again, and nothing was sent.
  - A thrown dagger of the joiner's: shown in the host's game in flight, then placed there as a drop.
  - A mage casting at the joiner and the test explosions: 11 magic missiles and 6 explosions shown in the
    joiner's game; the joiner's health fell in exactly the 16 hits the host sent.
  - The loot test (56 of 56 items after the level changes, 15 given, gold 48 and 48) and the stairs, down
    and revive test passed again; the decoy saves were unchanged.
  - Not seen in a picture: a copy in the host's game (the joiner's figure stood in the way); only the logs
    show those.
- The way out and the orb, found while building it:
  - The game's way out is the stairs up from the first dungeon level, for a player with no warp to go back
    through (`Game.changeLevel`): with the orb in that player's pack it calls
    `GameApplication.ShowGameOverScreen(true)`, which warps to the ending level named in `data/game.dat`
    (`levels/camp-ending.bin`, named "???"), where the same call ends the run as won. Without the orb the
    game shows "Cannot leave without the orb. The door is stuck."
  - A warp puts a "travel path" on the player, and stairs keep it: stairs up from a level reached under one
    go back through the warp (`Game.doLevelExit`) instead. The first Dungeon 1 of a new game is reached from
    the way-in level, and in the tests it had either a door out in the wall (below) or stairs up that led
    back to the camp; the Dungeon 1 below the camp's own stairs down has the way out. The test helper's
    descent (`dungeon`) left the host with that path and the joiner without it, so the two games disagreed on
    where the same stairs led until the host's game said.
  - Most first floors have no stairs up but a door: an `ExitTile` among the level's tiles, which makes the same
    call as the stairs when a Use lands on it. It is not an entity, so until 0.5.3 the party rule did not see it: a
    Use went straight to the game, which looks only in that player's own pack. `PartyStairs.exits` now gives the
    rule a stand-in `Stairs` at each, never put in the level. Others have a button that opens hidden stairs.
    READY's orb byte says whether a game knows the door (8); a player whose game does not counts as at it when near.
  - `Player.isHoldingOrb` is not "has the orb": the orb's pickup sets it for good, and it means the escape
    has begun. The game ties to it its faster, harder monster spawns, a chase near the stairs up, the escape's
    flashes and shakes, the action music, and which triggers and people a level keeps when it is loaded. The
    way out looks in the pack instead.
  - The ending level holds a message to talk to, which at its end sets off a `TriggeredGameOver`; both act only on
    the player who sets them off, so each game runs its own. Since 0.5.3 a game that comes to its win screen says so
    (`Link.WON`) and the others, if they are in the ending level, go to theirs.
- Tests of the way out, 2026-12-13, each a pair of games on one PC, no exceptions in either log:
  - Both players at the way out with no orb in either pack: the game's own message in each game (seen in a
    picture from the host), and nobody waited there.
  - The host laid the orb and the joiner picked it up with Use: the escape began in the host's game a frame
    later (the music and the flag), both stood at the way out, and the host's game warped to the ending and
    sent it; the joiner took it. The joiner used the ending first and got the game's win screen while the
    host still played; the host then did, and the game deleted the co-op save, as it does for a win.
  - The host carrying the orb: the game's own check let the party out; both reached the ending and both
    finished.
  - Stairs up that lead back to the camp (the test helper's way down left the host with the warp's path):
    the party went back to the camp together, and both games called them stairs up, not the way out.
  - The stairs, down and revive test and the loot test (58 of 58) passed again; the decoy saves were
    unchanged.
  - 2026-12-16, real Use presses at real ways out: a guest's orb and the host's orb at a door; three players at a
    button exit with a guest's orb; a 0.5.2 guest with the orb beside a door. The talk in the ending by the host,
    by a guest, and by the third of three players: every game of this version came to its win screen.
  - Not tested: a real orb carried up from the boss's level; a partner on 0.3.3 or before (from reading the code, they send no
    orb byte and ignore the one sent to them).
- Menus, found while building `Menus`:
  - The game stops for a menu in one place: `GameScreen.render` skips the game's tick while the menu on top has
    `Overlay.pausesGame` set. Most menus have it; the character screen doesn't, so the base game already runs
    under one. A menu that takes input clears the game's held keys when it opens (`Overlay.show`), and the
    map sets its own input only if it stops the game when it opens, so clearing the flag after it opens keeps
    it working.
  - The mod runs before the game each frame (`postRunnable`), so a menu opened during the game's frame stops
    at most that one frame. The features that skipped their turn while a menu stopped the game (`Monsters`,
    `Fixtures`) now go on with it.
- Tests of menus, 2026-12-13, a pair of games on one PC, no exceptions in either log (the test helper's report
  carries the menu on top and the game's own clock, `Game.time`, which counts only while the game runs):
  - The host's pause menu, twice, with a skeleton on the joiner: the host's clock went on (1088 to 1807 over
    the first) and the joiner went on losing health to the skeleton.
  - The joiner's pause menu: the joiner's clock went on and they kept being hit (149 to 131 health).
  - The joiner left while the host's pause menu was open: the host's clock stopped at once, as alone.
  - The stairs, down and revive test passed again; the decoy saves were unchanged.
  - Not tested: other menus than the pause menu (the map, a level-up, a message, the Multiplayer window), which
    go through the same flag; a gamepad held during a menu.
- Flames on furniture and doors (`Burning`, 0.5.3). The game tosses a coin for whether a blow of fire lights a
  breakable or a door, hangs a `Fire` from it, and that fire wears it down and spreads. The host sends every such
  flame once a second and at each change (`Link.FIX_FIRE`); a joiner shows them as fires that harm nothing, as on a
  burning monster, except that each joiner's game lets them burn its own player: the host's flames run in the game's
  own loop, where no joiner's stand-in is ever found. A flame lit in a joiner's game is taken off the copy and told to the host at the end of
  `FIX_HIT`. Three things the game does: it runs nothing that hangs from a thing too far from its own player (the
  host's game does that itself when a joiner is near); of several flames on one thing it often fails to take away
  one that burnt out, which then goes on burning; and it hangs the first flame of a level's door at 0, 0 in the map
  unless the door already has a list of what hangs from it.
- What an out player hears (`Ears`, 0.5.3). The game works out a sound's volume from its own player, and one that
  would be silent is made, never started, and cleared away in the same frame, so nothing that looks at the level each
  frame sees it. While this player is out, the level's list of things to clear away (`toDelete`, transient, so never
  saved) is one that looks at what is put on it, and the sound is started from where the view is. Tested on 2026-12-16
  with two and three games on one PC, the host out and a guest out, by counting the sounds started; not listened to.
- Players' bombs (0.5.3). Nothing is hurt twice because each player is hurt in one place. The host's bombs, lit or
  thrown, take their turn with the stand-ins in the level (`Monsters.hazard`), so what they do reaches a guest as a
  monster's bomb does. A guest's bomb ends in that guest's game, and each other game does to its own player what the
  game's own explosion would (`Flight.hurtMe`), from the copy it already has of the bomb. The game lets what a player
  throws pass through players, so the thrower's game looks for a hit itself (`Flight.contact`). A bomb held too long
  is never in the level and goes off again every frame it stays in the hand: the first blast is sent with its strength
  at the end of `FLY_BOOM`, the rest only to be seen. An attack-key tap drinks a potion; the drop key throws it (`toss=`).
  Tested on 2026-12-16 with two and three games on one PC: host to guest, guest to host, guest to guest, bombs, Fire
  Bombs and their flames, poison and paralysis, healing (host to guest), a guest knocked down, and with 0.5.2 on
  either side. Not tested: between two PCs, and a lightly tossed potion that breaks on a monster beside a player.
- A Fire Bomb's flames (`FloorFlames`, 0.5.3) hang from particles, which are never saved or sent, so only the game
  whose bomb it was had them. That game goes on doing the burning and tells the others where each flame is
  (`Link.FLY_FLAMES`, passed on by the host like the rest of what flies); they show flames that
  burn only their own player.
- Corpses (`Corpses`, 0.5.3) are things of their own in the game, with ten health, made in each game when a monster
  dies there. The host numbers its own and tells everyone all of them when one changes and every two seconds. A
  guest's game pairs each with its nearest corpse of the same monster, and sends what its own player did to one.
  One it has no corpse for (the monster died before the guest ever saw it) it asks for. A burst corpse stays in the
  level, hidden, with no health. The game moves nothing far from its own player, so the host runs a corpse that is
  moving or burning near a guest.
- A block that starts when a player walks into it (`Mover`, ON_PLAYER_TOUCH: the spider pit's pillar with the key)
  is told by the player's own step, which then stops short: the player never overlaps it. So the host looks for a
  guest's stand-in within 0.05 of its side (`Fixtures.against`, 0.5.3), besides one standing on it. The pit is
  `levels/spider-pit.bin`, entered by a warp from a shop level; its ambushes are touch triggers, which guests set
  off before this too.
- Sounds that repeated, found while fixing 0.5.3. A pressure plate's animation is done and not done again many
  times a second under someone who stands on it; the game's own sounds go by the mover's private `didStart`, and so
  does `Echoes`. A breakable that breaks when stepped on takes all its health at once (a thousand and one on a
  joiner's copy), so the host's copy stands at -1000 for a moment, and the joiner's spare thousand came to exactly
  nothing: it broke there too, with what was inside. A joiner's breakables now have an endless `breakDelay`.
  What a broken thing leaves for good (a mark on the floor, an area with an effect) the joiner's game makes from its
  own copy when the host says it broke (`Fixtures.leave`), unless the game chose among several by chance; a monster
  or loot out of it is the host's. An area
  that gives a status effect (the puddle a spider's egg leaves) gives it anew every frame, also to a joiner's copies.
  The game starts no sound at all when its volume is zero, as it is in the test copy: `SoundTest` turns it up a touch.
- What the host's world does to the joiner, found while building `Echoes`, `Ailments` and the rest:
  - A monster's knockback is not a call the mod can catch: the game sets the speed of whoever its swing
    landed on. The stand-in's speed is read after each monster's turn taken against it, and taken away again.
    An explosion's push (`applyPhysicsImpulse`) and a status effect (`addStatusEffect`) are calls, which the
    stand-in writes down. All three go in the same list as the hits, so the joiner's game does them in the
    order they happened, and it moves its player for a knockback only when the swing before it landed.
  - The game's trap looks for what stands on it in the level's own list and in the player seat, where the
    stand-in never is; the stand-in on a trap sets the trap's own flags as the game does for its player. The
    game's teleport picks where to send things from the trap's own position, so the stand-in is sent with
    the same pick, and the game moves the trap itself too when it fires (it counts as something standing on
    it): where the trap was is taken before its turn.
  - The game's teleport kills whatever stands where it lands. With both players on one trap the joiner would
    land on the host; the host's health is put back when that happens.
  - Buttons and triggers go off in their tick, not in a call the mod sees; each has a state that goes from
    waiting (or triggered) to resetting (or used up) at that moment, which the host watches. A light's and a
    particle emitter's own reaction to a trigger is to switch (`onTrigger`), so the joiner's game calls it on
    its own copies, which both games have from the level, rather than being sent a state: a particle
    emitter that bursts once goes back by itself within a frame, so watching its state would miss it.
  - A status effect on a copy would be the joiner's doing to the joiner's game (`Fight` sends it to the host)
    and would change the damage the joiner's hits do (a shield halves it). The effects are carried by an
    actor of the game's own kind that stands where the copy is, ticked by the mod.
  - The game's flame on a burning monster is a `Fire` hanging from it, which runs only when the monster does.
    A burning copy gets a `Fire` of the game's own in the level beside it instead (never saved), moved with
    the copy, with its timers to burn and to spread held off, so it burns and lights nothing.
  - Anything can switch a linked light (buttons, triggers, doors opening or closing, breakables breaking,
    movers at several moments of their own), so the host watches the lights, not what switched them: each
    light and repeating particle emitter with an id, once a frame, and the joiner's game is sent its state
    (on or off, not a switch) and finds its own by kind and place. A one-shot emitter goes back by itself
    within the frame it bursts, so it is still sent with the button or trigger that set it off.
  - A burning monster's flames hit the joiner with fire damage, which can set the joiner's player alight by
    the game's own rule; the joiner then burns the monster touching them, as a burning player does alone, and
    that counts as the joiner's hit (seen in a test: "hit SKELETON 1 for 1 ... carrying BURNING" with no swing).
- Tests of what the host's world does to the joiner, 2026-12-13, each a pair of games on one PC, no exceptions
  in either log:
  - A skeleton on the joiner: 16 knockbacks sent, 13 done by the joiner's game (the other swings missed on the
    joiner's armour). A second skeleton set burning by the test: burning shown on the joiner's copy, and on the
    first skeleton when the fire spread to it on the host; gone when it died.
  - Explosions of 2 that slow, beside the joiner: each pushed the joiner (0.03), hurt them and put the game's
    slow effect on them for 350 ticks.
  - A slowed skeleton: slow shown on the joiner's copy.
  - A teleport trap put under the joiner: the joiner stepped on it, it clicked in both games, and the host's
    game sent the joiner from 22.5, 6.5 to 7.5, 49.5; the joiner's game moved its player there with the
    game's flash (and its record of being teleported), and the host's game then showed the joiner there.
  - The test gate (`gate`, `press`): the button's sound and the linked light (switched off, then on again at
    the second press) in both games; the gate's start sound, its running sound and its stop sound in the
    joiner's game, and on the way back the running sound only (it has no return sounds). Again with the
    lights sent as their state, and a second light the gate switches when it stops: both switched off in the
    joiner's game as on the host.
  - A burning skeleton four tiles from the joiner: the game's flame on it in the joiner's game (a picture,
    `test\flame-on-joiner.png`), and nothing hurt by it there.
  - The stairs, down and revive test, the fight test (the joiner's kill counted for the joiner) and the loot
    test (both games agreeing on the 63 items of the last level) passed again; the decoy saves were unchanged.
  - Not tested: a teleport trap set off by a trigger (`TriggeredTrap`); paralysed, poisoned and invisible
    monsters (they go through the same code as burning and slowed); a trigger's message in the joiner's game;
    a real level's lights linked to a button; both players on one teleport trap; a partner on 0.3.4 or before (from reading the code, they ignore the new messages).
- Monsters' health and experience, found while building `Toughness` (0.4.0):
  - A monster's health is set when the game makes it: its level adds to its most health (`maxHp`), and
    `Monster.init` makes its health (`hp`) that most, except when the level is being loaded from a save. A
    saved level keeps both. So a monster whose two numbers are multiplied keeps them through a level left and
    come back to, and through the co-op save.
  - A monster's experience on death is 3 and its level, given to whoever is in the game's player seat. The
    level also sets its attack and its loot, so the mod leaves the level alone and adds the rest of a tougher
    monster's worth when it dies (or sends it to the joiner whose kill it was).
  - The game keeps a creature's experience points in `Actor.exp` and only ever reads or adds to it for its
    player; the game's data never sets it on a monster. It is saved with the monster in the level and goes
    with the level and with a monster sent whole. That is where the host's game marks a monster that has had
    its toughness, with the factor (`0x4D50` in the top half, the factor in hundredths in the bottom half), so
    no class of the mod is ever saved or sent and no game class changes. A monster without the mark gets its
    toughness once, when first seen.
  - Monsters made after the level: the game's own spawns now and then (faster once the orb is taken), spawners
    (`MonsterSpawner`, which is also how a red slime splits when it dies: into two more, with chances of 45%
    and 40%), a corpse that rises as undead once the escape has begun, and a monster's own `spawns` when it
    dies. All go into the level's lists, where the host's game finds them. A monster that appears during a
    monster's turn the mod runs is given its toughness by `Mirror` before it is sent.
  - The joiner's copy must have the host's most health as well as its health: the game caps a monster's health
    at its most whenever it is hurt, so a copy with the old most would have lost more to a hit than the hit
    did, and the joiner's game would have sent too much. The copies get it with the level and with a monster
    sent whole, so nothing new goes over the wire.
  - A host that hosts with F9 loads its level alone a few seconds before anyone joins. Monsters it sees while
    alone are left as the game made them and unmarked, and are given their toughness in the frame someone
    joins, before the level is sent to them.
  - Only a mark with a number the mod could have given (x1.5 to x4.5 in steps of a half) counts as one, and
    the host no longer shows a monster a joiner's game sends as a thing in flight: a changed joiner game
    could otherwise have sent a "dead monster" worth any experience to the host's player.
- Tests of tougher monsters, 2026-12-13, games on one PC by address, no exceptions in any log, the decoy saves
  unchanged:
  - The host alone (`--solo`): the 24 monsters of a new Dungeon 1 all left as the game made them, none
    marked.
  - The host alone into Dungeon 1 (26 monsters untouched), the run closed, then continued and joined by a
    member: all 26 given x1.5 when the joiner came in (a thief 4 to 6), and the joiner's copy matched 26 of 26.
  - Two players: every monster of a new Dungeon 1 x1.5 (a thief 7 to 11, a mage 1 to 2), and a skeleton put
    there by the test 12 to 18. The joiner killed it with a sword: 18 to 12 to 5 to 0 on the host and the same
    in the joiner's copy; the joiner's experience 0 to 6 (the game's 4 times 1.5), the host's stayed 0. The
    host killed another: the game gave 4, the mod added 2, 0 to 6; the joiner's stayed 0.
  - Four players (`run-party.sh`): the 40 monsters of a new Dungeon 1 all x2.5 (a thief 4 to 10).
  - The run continued after closing both games: Dungeon 1's 31 monsters all "before", at the same health (a
    thief made 11 of 11 from 7 still 11 of 11), none given it again; down to a new Dungeon 2 (16 given x1.5), up to
    Dungeon 1 (31 before, 0 now) and down again (16 before, 0 now).
  - A co-op save made by the build before this, continued from the waiting room with a joiner: its 27 monsters
    given x1.5 once on loading; continued again, all 27 "before", none again.
  - The stairs, down and revive test, the fight test and the loot test (90 of 90 and 100 of 100 items, gold 48
    and 48) passed again.
  - Not tested: a joiner's kill with three or more players; a game's own spawn, a spawner, a slime splitting
    or a corpse rising (the mod's own spawn goes through the same level list); the host alone finishing a
    tougher monster after everyone left (the extra experience is then added by `Toughness`, from reading the
    code); a boss; anything over Steam; play by people.
- The game's mods, found while building `Mods` (0.5.0):
  - The game's list of mods is `.` (the game itself), each folder in `mods`, and each Workshop item Steam has
    downloaded (Steam gives their folders). A mod is on unless `save\modslist.dat` says it is off; the game's
    own Mods menu writes that file, and so does the mod check's Switch on and off, through the game's own
    `ModManager`. Test option switches (`modsoff=`) are kept out of the file.
  - The code mod loader loads every enabled mod's `java` folder once, when Delver starts. So a code mod
    switched on or off needs a restart, as does a Workshop item that arrives while the game runs.
  - Data is read at different times. Each run's start reads items, monsters, entities, the HUD, animations
    and the player's start again, from the mods on at that moment, and each new level reads the generator
    and its themes. But `game.dat` is read once (and kept), and `spritesheets.dat`, `walltextures.dat`,
    `shaders.dat` and `strings.dat` when the game starts. That is why a mod switched on with any of those,
    or switched off with a `game.dat`, waits for a restart, and any other switch counts from the next run.
    `tiles.dat` is read once, when the game's tile list is first used, so it is start-only too; and
    `excludes.dat` adds to a list of excluded files that the game never empties, so switching off a mod with
    one waits for a restart. Levels are read as `.bin` or `.json`; the `*-splash.bin` levels are only the
    scenes behind the title, death and win screens.
  - A Workshop item's `modInfo.json` gives its id and title; one without it is known by its Workshop
    folder's name (the id). Of the Workshop mods looked at, some are only a generator (new dungeon pieces),
    some only music, some data files at the top of the folder: the check counts `.dat`, `.bin` and `.json`
    files anywhere for that reason.
  - Steam's library in the game (steamworks4j 1.6.0) could subscribe to an item (`SteamUGC.subscribeItem`),
    but the mod does not: a list from another game or a lobby can name any item under any name, the game
    switches a new folder on by itself, and its code would run at the next start. The mod only opens the
    item's page in Steam's overlay (`activateGameOverlayToWebPage`), never from a test game.
  - The code mod loader puts a mod's `java` folder on the class path and starts the classes its `main.txt`
    names; `.jar` files are counted too, in case. A `main.txt` of only `#` lines starts nothing (the
    stand-in code mod is one).
  - The game's font has no `;`: it draws nothing in its place, so a sentence with one reads as if run
    together. The mod's new text uses full stops and colons.
- Tests of the mod check, 2026-12-14, pairs of games on one PC by address (Steam off), sharing one `mods`
  folder with the stand-in mods (`tools/stand-in-mods.sh make`), told apart with `modsoff=` and `modsgone=`:
  - Looking at the mods: the art-only stand-in listed as only for this player, the five others counted with
    their ids and hashes (the two Workshop versions with different hashes), in a few tens of milliseconds.
  - Same mods: the joiner welcomed, its list "the same as the host's" in both logs. The waiting room by menu
    with the same mods: in, Ready, Start, welcomed from the room; the joiner's Mods page in the room showed
    "Your mods match the host's".
  - A stand-in missing, one the host does not use, another version, and all three at once: each refused with
    the reason naming the mod ("Your mods are not the host's. Missing: StandInRules." and so on), and the
    joiner's window opened on the host's mods with Open page (first built as Subscribe, see below), "ask the
    host" and Switch off where they belong (pictures at 1280x720 and in the small window).
  - Only the art-only stand-in different (`modsgone=StandInArt` on the joiner): welcomed.
  - Switched off on the joiner: refused, "Switch on" pressed on the Mods page, the next join welcomed; the
    test copy's `save\modslist.dat` then held only `"mods/StandInRules": true`, and a game started after
    that counted StandInRules as on without any test option.
  - The host's Mods page: the tick boxes, one unticked by menu (written to `save\modslist.dat` as off), the
    two Workshop versions of one name told apart by folder; a code mod unticked made the window say
    "Restart Delver first", and Host was then refused with that line.
  - The saved run: hosted once (its `mods.txt` written), then continued with a stand-in switched off: the
    waiting room showed "This run was played with other mods" and "Now off: StandInExtra", the run
    started, and `mods.txt` then held the new list.
  - A joiner and a host saying protocol 5 (`protocol=5`): both refused with "The host has a different version
    of the multiplayer mod".
  - Broken lists (`modsgarbage`, too many lines, and `modsgarbage=short`, a control character in an id): the
    host refused with "Your game's list of mods could not be read"; a host sending a broken `MODS` left the
    joiner's game logging "does not read ... left out" and joining as before (the host still checks). No
    exception in any of these logs.
  - The host's Mods page with a player in the room: a tick box pressed changed nothing and the page said
    "Players are in your room: remove them or close the room first"; `save\modslist.dat` was not written.
  - The refused joiner's page in the small test window: first cut off at both sides (a page was shrunk only
    for its height); now shrunk for its width too, and shown whole.
  - The stairs, down and revive test, the fight test and the loot test (94 and 94 items, gold 48) passed
    again with no stand-in mods ("mods of Ben: none: the same as the host's"); the decoy saves unchanged.
- The mod check after a review, 2026-12-14, the same way:
  - Subscribe is gone: a review pointed out that a list from a stranger can name any Workshop item under any
    name, and the game switches a new item on, its code run at the next start. Open page pressed in a test
    game logged that it was asked for and not done; the page shows "Workshop item 1000000001" and the line
    about Workshop mods running code.
  - A guest who switched a stand-in off in the room (`modsoffat=20:StandInExtra`): their game told the host
    within two seconds ("Ben's mods in the waiting room: ...: NOT the host's"), and Start refused them
    ("refused Ben at the start: Your mods are not the host's. Missing: StandInExtra."), their window then
    showing the host's mods. With `modsquiet` (the guest tells the host nothing), Start let them in and
    their own game left as the run started: "left as the run started: Your mods changed and are not the
    host's any more"; the host logged them gone, and went on.
  - A code mod's source file edited while the game ran: the folder was looked at again, its hash stayed the
    same, and hosting went on. Its `main.txt` edited: "StandInCode changed on disk since Delver started",
    and Host was refused with "Restart Delver first: StandInCode changed since it started".
  - The stand-ins' `java\src\StandIn.java` and `levels\standin-splash.bin` are not counted (the art-only
    stand-in stays only for you). Same mods, the art-only difference, and each refusal passed again; the
    host's page shows the two "Stand-in Workshop Rules" apart by their folders, boxes lined up on the left.
  - The stairs, down and revive test, the fight test and the loot test (55 and 55 items, gold 48 and 48)
    passed again; the decoy saves unchanged.
  - Not tested: the Workshop page in Steam's overlay (a test game opens none), a real Workshop item
    arriving or updating while Delver runs, the lobby's list of mods read by another Steam account (or kept
    up to date when the host switches mods in the game's own Mods menu), the friends and public lists'
    "needs other mods" (no second account to host), a real code mod switched by the page (the stand-in
    starts nothing), `tiles.dat` and `excludes.dat` in a real mod (the rules for them are from reading the
    game), and more than 64 mods.
- Not tested: picking up by mouse click; drops other than the Drop key; spikes and falling floors against
  the joiner; the party going through a warp together; a real keyboard on the co-op keys; a window closed
  by its close button; two PCs with real network delay; how a downed
  player looks in the other game; back views of a mod's own monsters; a texture reload in the middle of a
  level; back views in a hosted game with nobody joined; F7 on a real keyboard; a partner on 0.3.2 or
  before (that it ignores the figure message is from reading the code); and a name with letters outside
  the game's font (cut down in the code, not seen).
