# Changelog

The first `## ` heading is the version `tools\package-workshop.ps1` puts in the Workshop item's `version.txt`.
For each upload, add a heading here and write the change notes for Steam in `workshop\changenotes.txt`.

## 0.1.0 (2026-12-12)

First test release on the Steam Workshop.

- Two-player co-op: the host's game runs the world (monsters, items, doors, buttons, triggers, movers, spikes and
  breakables), the joiner's game shows it and sends the host what the joiner does.
- Monsters go for the nearer player; their swings, arrows, spells and explosions hit that player.
- Shared loot, first come; gold split evenly; full experience for both players on every kill.
- Stairs and warps wait until both players are at them.
- Downed at zero health, revived by the partner holding Use for 3 seconds; the run ends when both are down.
- A co-op save of its own on the host's PC, with a new character for each player and the joiner's character
  kept in it. The single-player slots are never read, written or deleted.
- Keys: F9 host, Shift+F9 new run, F10 join, F11 leave.
- Keys, continued: F8 (host, pressed twice) invites the Steam friends who are online.
- Joining is through Steam (a lobby for the run; F10 joins a Steam friend who is hosting; only Steam friends
  connect), or by address (`multiplayer-join.txt`, TCP port 47800).
- A setup launcher, run from Delver's launch options, that puts the code mod loader (the same one as Delver HD's)
  into delver.jar, keeps delver.jar.original, puts the loader back after a Delver update, and starts the game.
