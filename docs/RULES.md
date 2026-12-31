# Co-op rules

How a co-op run of Delver plays. "Decided" rules were chosen on 2026-12-12; "proposed" ones are defaults
nobody has confirmed yet. Rules marked "built" are in the mod and tested with two games on one PC; the rest
are not built (see [STATUS.md](STATUS.md) for where the mod stands).

## Decided

### One shared world (built, for two players)
There is one dungeon, and the host's game runs it: monsters, doors, traps, chests and loot. The other
players' games show what the host's game says and send it what their player does.

As built: monsters, items lying in the level, doors, buttons, triggers, movers, spikes and breakables are the
host's. What the joiner does to any of them (a hit, a Use, a pickup, a drop) is sent to the host, which does
it. Things in flight (arrows, spells, monsters' missiles, lit bombs, thrown items) are shown in both games;
the game they were shot, cast or thrown in still decides what they hit. What the host's world does to the
joiner (a monster's knockback, an explosion's push, a status effect, a teleport trap) is done in the joiner's
game by the game's own rules; the host's monsters' status effects, and the sounds, messages and lights of its
buttons, triggers, movers and traps, are shown in both games.

### Stairs: everyone must be ready (built)
The floor changes only when every living player is standing at the stairs. A player waiting there sees who
the party is waiting for. Players are never on different floors (the game holds one level at a time).

As built: being at the stairs means having pressed Use on them and staying within a tile and a half. Warps
between levels follow the same rule, and so does the way out of the dungeon (below). A button that opens stairs
(the camp's stairs down have one beside them) counts as those stairs. The one waiting is told "The party goes
down only when everyone is here"; the others are told who waits and "Go there and press E: the party goes down
together"; a player who walks off the stairs is told the party will not go without them. Should the game try to
change floor in some way the rule did not catch, it is held in the level and that player waits at the stairs
instead (0.5.1).

### Death: knocked down, revived, or out until the next floor (built)
A player who runs out of health is knocked down where they fell, with a short time to be revived: 16 seconds
the first time in a run, 2 seconds less each further time, never under 4. While down they can crawl slowly
and do nothing else; monsters leave them alone and nothing hurts them. The other player revives them by
standing over them and holding Use for 3 seconds, doing nothing else meanwhile; the time stops while they
do, and letting go or stepping away starts the revive over. If the time runs out the player is out: nobody
can revive them, the other game no longer shows them, and their view follows the other player until the
party reaches another floor, where they stand beside the other player again. The run ends, as a normal death
does, when nobody is left standing. (After Gunfire Reborn's revive, where the dead come back at the next
stage.)

As built: the reviver must be within 1.25 tiles; a revived or returning player has a quarter of their
health; a crawl is 0.5 tiles a second; the count of knock-downs starts again with a new run, and also when
the game is closed and the run continued.

### Loot: one world, first come (built)
Every item exists once; whoever picks it up has it. Players can drop items for each other. Gold belongs
to whoever picks it up, and players can give each other gold (decided by the owner on 2026-12-16; until 0.5.2 it
was split evenly).

As built: the host decides who was first. Gold is given from a menu page, from anywhere on the
floor. A key is used from
the pack of the player who opens the door.

### Characters: fresh for each run (built, for two players)
A co-op run starts at the camp with a new character for every player. It is saved as a co-op run on the
host's PC, apart from the three single-player slots, and the same group can continue it later. Nobody's
single-player save is read or written.

As built: the run is `save\20` on the host's PC, and it holds each joiner's character. Starting a new run
moves the old one aside instead of deleting it. A character saved or sent while knocked down or out comes back standing with a quarter of its health. A first-ever run starts in the game's opening wilderness, as a first single-player
game does, not at the camp.

## Proposed

| Rule | Default |
|------|---------|
| Reviving (built) | Hold Use on a knocked-down player for 3 seconds; they get up with a quarter of their health. As built, the reviver must be within 1.25 tiles, the countdown stops while the revive goes on, and a down player whose partner leaves or disconnects gets up. |
| Watching (built in 0.5.3) | A player who is out watches a standing player on the same floor: the nearest at first, then the next with each press of attack. |
| Downed and stairs (built) | The stairs stay shut while a player is knocked down and can still be revived. A player who is out doesn't count; they come along and stand beside the other on the new floor. |
| Friendly fire (built) | Off, except for bombs and thrown potions (the owner, 2026-12-16). Players' weapons, arrows, spells and other thrown items don't hurt other players. Traps and explosions hurt everyone. As built: monsters' explosions and potions, and the level's traps, hurt both players, and a teleport trap sends either; from 0.5.3 a bomb or potion a player throws hurts every player near it as it hurts the thrower, with its effect (a healing potion heals), and so do the flames a thrown Fire Bomb leaves on the floor; burning furniture burns whoever stands in it, whoever lit it. |
| Experience and kills (built) | Each player has their own. A monster's experience and the kill go to the player who hurt it last, and to nobody else. A monster made tougher for the number of players (Difficulty) is worth its experience times the same number, rounded (0.4.0); a kill still counts as one. Burning, poison and traps count for whoever hurt it last; a monster neither player had hurt counts for the host. As built: the joiner's hits are known exactly; the host's are worked out by the host's game (a loss of health the joiner didn't cause is the host's, unless the joiner hurt the monster last and the host wasn't attacking at that moment). |
| Difficulty (built in 0.4.0) | Monsters' health goes up with the number of players: times 1 + 0.5 for each player beyond the first (x1.5 for two, x2.5 for four, x4.5 for eight), counting everyone in the session, knocked-down and out players too, when the host's game first sees the monster with anyone else in the run (a host playing alone meets them as in single player). Their damage, their numbers and the loot are as in single player; bosses get the same as the rest. A monster keeps what it was given when players join or leave; one that appears later gets the count then. The 0.5 is a first guess, to be tuned after playing (as Gunfire Reborn and Roboquest do it: tougher monsters, the same damage). |
| Pausing (built) | Nothing pauses the world: not the inventory, not the menu. As built: while two games are connected, no menu stops either game; alone, the game's menus stop it as before. |
| Party size (built in 0.4.0) | The host chooses, two or more, with no limit of the mod's own (from 0.7.0; eight before; four until it chooses): Fewer and More in the waiting room, and on the pause menu's Multiplayer page while hosting the run, never below the players already in. It is kept in the host's settings for the next session. Every game in the room shows the host's number. Past eight the buttons go in larger steps. `Session.MAX_PLAYERS` (250) is what a Steam lobby has room for. |
| Joining (built) | New players join at the camp, before the first descent. A player who was in the run can rejoin at any time and appears beside the party. As built: a new player can join until the party goes below the camp, and is refused, and told why, after that; several joiners (0.4.0), up to the host's party size, and a player beyond it is told the party is full (in the room and in the run alike). |
| Mods (built in 0.5.0, not released) | Everyone in a run has the same mods that change the game (code, items, monsters, levels, the game's settings), each the same version; mods that only change pictures, textures, sounds or words are each player's own. Delver HD and this mod are not checked. As built: a joiner whose mods differ is refused, told which, and shown what to do (open a Workshop item's page and subscribe there, switch on, switch off, or ask the host: the game never subscribes for them); the host switches its own on the Mods page, not while anyone is in its waiting room; a guest who switches mods in the room is checked again at Start; the saved run remembers its mods and continuing it with others is allowed, with a note. |
| Leaving (built) | A player who disconnects keeps their character in the run's save. If the host leaves, the session ends and the run is saved. As built: the character is as the host last received it (at most a second or so old); the joiner goes back to the main menu. |
| Winning (built) | The run is won when the party leaves the dungeon with the orb, whoever carries it. As built: the way out waits for the party like any stairs and opens with the orb in either pack; the escape begins for both when either picks it up. In the game's ending level the first player to finish finishes it for everyone (0.5.3). |
| The orb is never lost with a player (built, 0.6.0) | A carrier who runs out of time puts the orb down where they fell; one who leaves, or whose game closes, leaves it where they stood, and it is taken out of the character kept for them. A player who is only knocked down keeps it. In 0.5.3 it stayed in their pack. |
| Levels of floors (built, 0.6.0) | In a Custom Game level of floors, monsters, name tags and distances work as if the floors were stacked; the level's door is the way out. A player who is out is back, beside the player who got there, when a standing player reaches a floor the party has not been on (deeper than any before the orb is taken, higher than any since), else when the party gets out. |

## More than two players (built in 0.4.0, tested with up to ten games on one PC)

Defaults chosen on 2026-12-13 while building; the owner can change any of them.

- **Monsters** go for the nearest player they could notice who is standing, the host included. A monster in
  the middle of an attack keeps its target, and its last target counts as half a tile nearer. Knocked-down
  and out players are left alone.
- **Stairs, warps and the way out** wait for every player who is not out. The waiting line names who the
  party is waiting for. A player who is not in the level yet (still loading, or just joined) holds the stairs
  shut; a player who leaves stops counting. When the host is out, the party goes with the first standing
  player at the stairs.
- **Revive**: any standing player can revive; Use picks the nearest knocked-down player in reach. One reviver
  counts at a time, the first whose word reaches the knocked-down player's game; a second is told someone
  already is, and takes over without letting go if the first stops. The countdown stops while a revive goes
  on. The run ends when every player is knocked down or out. A down player whose last partner leaves gets up.
- **Out**: the view follows the nearest standing player and moves to another when that one goes down or
  leaves. Everyone who was out stands beside the party on the next floor.
- **Loot**: first come among all players, decided by the host. Gold is all its finder's; anyone can give
  gold to any other player on the floor. An item given to a player who left before their
  game had it goes back on the floor.
- **Experience** goes to the player who hurt the monster last; a monster nobody had hurt counts for the host.
- **Joining**: several players, at the camp before the first descent; a player already in the run can come
  back at any time. Full at the party size the host chose. **Leaving**: one player leaving changes nothing for the rest;
  the host leaving ends the session for all.
- **Difficulty**: monsters' health, and the experience they are worth, go up with the number of players (see
  the Difficulty row above); nothing else is tuned for it.

## What each rule needs from the game

- **One shared world** is most of the work. The joiner's game must stop running its own monsters and loot and
  mirror the host's, and the host's monsters must see more than one player. The game refers to "the player"
  in 293 places, so the second point was the main technical risk. The spike showed it can be done for
  monsters' own turns; arrows, spells and traps still only know the host's player.
- **Stairs** needs the game's own stair use held back until the party is ready. (The game's switch that makes
  the player ignore stairs does not stop a Use on them, so it is no help: the mod takes the Use press before
  the game sees it, holds the buttons and warps that change level, and stands at the game's level change screen
  as a last check.)
- **Reviving** needs a player's death caught before the game ends the run and deletes the save, which it
  does on the frame after health reaches zero.
- **Fresh characters** needs a save location of its own. The game's saves are numbered folders, so a co-op
  run can use a number outside the three slots.

## Connecting (built)

- Messages go over a socket (an address, or a LAN) or over Steam P2P to a Steam friend in the host's lobby.
  Both carry the same messages.
- Over Steam the host connects only to a member of its lobby who is a Steam friend, or, when the host chose
  Public, to any member. The joiner joins a friend's lobby, or a public one it chose from the public list,
  and talks only to its owner. Anything from anyone else is dropped unread.
- Public is the host's choice, off until ticked, and remembered. A public run is listed for anyone with this
  mod, with the host's Steam name.
- The lobby has room for 250, so someone who enters it and never plays keeps no one out; who plays is the
  mod's to say (two players). It is marked full, and can't be joined, while the party is full, and is closed
  when the host's session ends.
- What the other game sends is loaded only as game things: every class named in a level, an entity or a
  character must be the game's own, one of a few of libGDX's and Java's plain ones, or another installed
  mod's kind of entity. A message that can't be read is dropped on its own; many in a minute close the
  connection.
- A player is gone when Steam says the connection failed, 3 seconds after they leave the lobby, or after 30
  seconds with nothing from them. Their character stays in the run as last kept.
- Over Steam a player is their SteamID, named by their Steam name.

## Build order

1. Spike: the host's monsters notice and attack a second player. Done 2026-12-12; it works (see "Found along
   the way" in [HOW-IT-WORKS.md](HOW-IT-WORKS.md)).
2. Host-run world: the joiner mirrors the host's monsters, doors and items. Done 2026-12-12; things in flight
   (arrows, spells, bombs, monster missiles, thrown items) shown in both games 2026-12-13; knockback, status
   effects, teleport traps, and the sounds and lights of the level's moving parts reach the joiner 2026-12-13.
3. Joiner's actions: attacks, pickups, doors and switches go through the host. Done 2026-12-12.
4. Stairs rule. Done 2026-12-12.
5. Downed and revive. Done 2026-12-12.
6. Co-op save, fresh characters, continue a run. Done 2026-12-12.
7. Steam lobbies and P2P beside the socket. Built 2026-12-12; not yet played between two PCs.
