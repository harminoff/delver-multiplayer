# Plan: from two players to many

Written 2026-12-13. The mod is built around "the other player", one of them. This plan replaces that with
"the players", a list, so that co-op works with two to four people now and other ways of playing (many
players, players against each other) can be built on it later. No ceiling is chosen yet: the number of
players is one constant, and nothing else in the code may assume a number.

The first thing to play is **co-op with two, three and four players**, tested with that many games on one PC.

## What changes for the player (version 0.4.0)

- Up to four players in a run: one host and up to three who join. `Session.MAX_PLAYERS = 4` is the only
  place the number lives.
- Everyone sees everyone: figure, name tag, attacks, knock-downs, things in flight.
- The wire protocol becomes `Session.PROTOCOL = 5`. A game on 0.3.x and a game on 0.4 refuse each other with
  the usual "different version" line. Everyone in a run needs 0.4.

## Rules for more than two (defaults chosen here; the owner can change any of them)

| Rule | With more than two |
|------|--------------------|
| Monsters | Each monster deals with the player nearest to it that is standing and that it could notice; knocked-down and out players are left alone, as now. |
| Stairs and warps | The floor changes when every player who is not out is at the stairs. The waiting line names who the party is waiting for. |
| Knocked down | Any standing player can revive. One reviver at a time counts: the first to start. The countdown stops while anyone is reviving. The run ends when nobody is left standing. |
| Out | An out player's view follows the nearest standing player, and they come back beside the party on the next floor. |
| Loot | First come, decided by the host, as now. Gold is split evenly among the players in the level; the one who picked it up keeps what is left over. |
| Experience | To the player who hurt the monster last, as now. |
| Friendly fire | Off, as now. |
| Joining | Several players can join, one after another or at once, at the camp before the first descent; a player already in the run can come back at any time. Full at `MAX_PLAYERS`. |
| Leaving | One player leaving changes nothing for the rest. The host leaving still ends the session for all. |
| Difficulty | Unchanged: nothing is tuned for the number of players yet. (Since built on top of this plan: monsters' health and experience go up with the number of players; see RULES.md.) |

## How it is built

### One host in the middle

The host's game still runs the world. Every joiner has one connection, to the host. Joiners never talk to
each other directly: what one joiner's game says about its own player (where it is, an arrow it shot, that
it is down) goes to the host, and the host passes it on to the other joiners. This keeps Steam's "who may
connect to whom" rule as it is (a joiner talks only to the lobby's owner), and it is the shape a larger
game needs too.

### Players have numbers

- Every player in a session has a **slot**, a byte: the host is 0, joiners get 1, 2, 3... from the host
  when they are welcomed. A slot is freed when its player leaves and may be given out again.
- `Peer` (new class) is one other player as this game knows them: slot, name, figure, where they are and in
  which level, what they are doing, their stand-in sprite, `Figure` and `NameTag`, and on the host their
  `Link`. `Main` keeps the list (`main.peers()`), never a single "other".
- The host tells everyone who is in the session with a new `Link.ROSTER` message (slot, name and figure for
  each player), sent whenever it changes. A Steam id never goes into it: other players get a name only.

### Messages

- New `Link.FROM`: host to joiner, a message that came from another joiner, with that player's slot in
  front. `Main` unwraps it; a feature sees the message with `from` set to that `Peer`.
- New `Link.TO`: joiner to host, a message meant for one other player (a revive), with the target's slot in
  front. The host handles it itself if it is for slot 0, else passes it on as `FROM`.
- Which message types the host passes on to the other joiners is said in one place (`Link.relayed(type)`):
  the ones a game sends about its own player (`POSITION`, `DOWNED`, `READY`, the `FLY_*` family, ...).
- `main.send(type, body)`: a joiner's goes to the host; the host's goes to every joiner.
  `main.sendTo(peer, type, body)`: to one player. A feature still never touches a connection.
- Rule 10 holds for passed-on bytes as for any: each game reads them only through `SafeLoad`, and the host
  checks a passed-on message's length and type before sending it on. The bad-message count is kept per
  connection.

### The Feature contract

`Feature` gains, with defaults that keep a not-yet-converted feature working as it does today with two:

- `received(type, body, game, Peer from)`: who sent it.
- `joined(Peer)` and `left(Peer)`: someone came or went. `stopped()` now means the whole session is over
  (for the host: nobody else is left, or it stopped hosting).
- Host: the level is sent per player (someone who joins late gets it alone), so the catch-up each feature
  does after a level is sent (monsters, loot, fixtures) is per player too.
- `together` stays: true when at least one other player is in this level and known. Features that care
  which player ask the `Peer` (`peer.here()`).

### The work, in order

**Step 1: the core (one agent, on this branch).** `Peer`, the list in `Main`, slots, `ROSTER`, `FROM`/`TO`
and passing on, per-player level sending, a stand-in, figure and name tag per player, per-connection
bad-message counts, several connections arriving in one frame. `Session` lets several joiners into a run
being played (the F9/F10 way) and keeps each one's character, up to `MAX_PLAYERS`. The old single-player
calls (`main.otherX()`, `main.standIn()`, `downed.otherKnocked()`, ...) stay for now as marked stand-ins
that mean "the first other player", so every feature still compiles and a two-game run plays exactly as
before. Per-player versions of the calls features make on each other are added beside them. A new
`tools/run-party.sh` starts a host and any number of joiners, each with its own identity, settings file and
log. Done when: the two-player regressions pass unchanged, and with three and four games everyone sees
everyone walk about at the camp.

**Step 2: the features (five agents at once, each in its own worktree, each with its own files).**

| Agent | Files | What "done" means |
|-------|-------|-------------------|
| A, the host's world | `Monsters`, `RemotePlayer`, `JoinerHash`, `Paths`, `Fixtures`, `Echoes`, their tests | Monsters notice, chase and hit any player; hits, pushes and status effects reach the right game; doors, buttons, plates and breakables work for every joiner and show in every game |
| B, monsters shown and fought | `Mirror`, `Fight`, `Ailments`, `Flight`, their tests | Every joiner shows the host's monsters, can hurt them, and gets its own kills; anything any player has in flight shows in every other game |
| C, loot | `Loot`, `LootTest` | Pickups, drops and races among any players, decided by the host; gold split among all |
| D, party rules | `Downed`, `PartyStairs`, `Menus`, `CoopTest` | Stairs wait for everyone; anyone revives anyone; the run ends when all are down; an out player follows someone |
| E, getting together | `Session` (waiting room), `Menu`, `Steam`, `Backs`, `NameTag`, `Dev`, `SaveTest` | The waiting room holds up to three joiners with a row, Ready and Remove each; the lobby is marked full at the limit; back views and name tags for every player |

**Step 3: together (here).** Merge the five, remove the stand-in calls, build, and run the regressions with
two games, then the same play with three and four. Then the docs (`README`, `RULES`, `CHANGELOG`, Workshop
text, `CLAUDE.md`) for 0.4.0. No push and no Workshop upload without asking.

## What this does not do

- No new way of playing yet. Players against each other, or a large free-for-all, needs things this leaves
  alone: friendly fire, a host that does not have to be a player, and sending each game only what is near
  it. With the numbers here every game is sent everything, and a player's position goes to every other
  twenty times a second, which is fine for four and not for forty.
- Still one level at a time for the whole party.
- Nothing is tuned for the number of players.
- It can only be tested with several games on one PC. Steam joining between PCs is as unproven as before,
  now for more than one joiner too.
