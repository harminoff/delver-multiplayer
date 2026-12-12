# Co-op rules

How a co-op run of Delver plays. "Decided" rules were chosen on 2026-12-12; "proposed" ones are defaults
nobody has confirmed yet. None of this is built: the mod today only shares a level and the players' positions
(see the README).

## Decided

### One shared world
There is one dungeon, and the host's game runs it: monsters, doors, traps, chests and loot. The other
players' games show what the host's game says and send it what their player does.

### Stairs: everyone must be ready
The floor changes only when every living player is standing at the stairs. A player waiting there sees who
the party is waiting for. Players are never on different floors (the game holds one level at a time).

### Death: your partner can revive you
A player who runs out of health is downed where they fell, not dead. Another player revives them by standing
over them. The run ends, as a normal death does, when every player is down at the same time.

### Loot: one world, first come
Every item exists once; whoever picks it up has it. Players can drop items for each other. Gold is split
evenly among the players when anyone picks it up.

### Characters: fresh for each run
A co-op run starts at the camp with a new character for every player. It is saved as a co-op run on the
host's PC, apart from the three single-player slots, and the same group can continue it later. Nobody's
single-player save is read or written.

## Proposed

| Rule | Default |
|------|---------|
| Reviving | Hold Use on a downed player for 3 seconds; they get up with a quarter of their health. Downed players don't bleed out and monsters ignore them. |
| Downed and stairs | A downed player doesn't count for "everyone ready" and can't be left behind: the stairs stay shut until they are revived. |
| Friendly fire | Off. Players' weapons, spells and thrown items don't hurt other players. Traps and explosions hurt everyone. |
| Experience | Every living player gets the full experience for every kill, whoever made it. |
| Difficulty | The same monsters as single player to begin with; tuned after playing. |
| Pausing | Nothing pauses the world: not the inventory, not the menu. |
| Party size | Two players first. Nothing in the design fixes the number; four is the aim. |
| Joining | New players join at the camp, before the first descent. A player who was in the run can rejoin at any time and appears beside the party. |
| Leaving | A player who disconnects keeps their character in the run's save. If the host leaves, the session ends and the run is saved. |
| Winning | The run is won when the party leaves the dungeon with the orb, whoever carries it. |

## What each rule needs from the game

- **One shared world** is most of the work. The joiner's game must stop running its own monsters and loot and
  mirror the host's, and the host's monsters must see more than one player. The game refers to "the player"
  in 293 places, so the second point was the main technical risk. The spike showed it can be done for
  monsters' own turns; arrows, spells and traps still only know the host's player.
- **Stairs** needs the game's own stair use held back until the party is ready. The game already has a
  switch that makes the player ignore stairs.
- **Reviving** needs a player's death caught before the game ends the run and deletes the save, which it
  does on the frame after health reaches zero.
- **Fresh characters** needs a save location of its own. The game's saves are numbered folders, so a co-op
  run can use a number outside the three slots.

## Build order

1. Spike: the host's monsters notice and attack a second player. Done 2026-12-12; it works (see "Found along
   the way" in the README).
2. Host-run world: the joiner mirrors the host's monsters, doors and items.
3. Joiner's actions: attacks, pickups, doors and switches go through the host.
4. Stairs rule.
5. Downed and revive.
6. Co-op save, fresh characters, continue a run.
7. Steam lobbies and P2P in place of the socket.
