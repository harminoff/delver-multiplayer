# Delver Multiplayer

Co-op for [Delver](https://store.steampowered.com/app/249630/Delver/) 1.08, for two players or many: the same dungeon, in the same run.
[On the Steam Workshop](https://steamcommunity.com/sharedfiles/filedetails/?id=3855135530).

![A party in the dungeon](workshop/screenshots/screenshot-5-party.png)

One player hosts and their game runs the world. Everyone sees, fights and uses the same monsters, items, doors and traps. At zero health
you go down, and another player can revive you. The party takes the stairs together. A co-op run has a save of its own, and
single-player saves are never touched.

It is an early release: most of it was tested with several games on one PC, and less between PCs.

## Playing it

1. Subscribe to [Delver Multiplayer](https://steamcommunity.com/sharedfiles/filedetails/?id=3855135530) and to
   [Harminoff's Mod Loader](https://steamcommunity.com/sharedfiles/filedetails/?id=3863781492) on the Steam Workshop. Every player does this, and has the same version.
2. Once, on Windows: in Steam, right-click Delver > Manage > Browse local files. Click `steamapps` in the address bar, open
   `workshop > content > 249630 > 3863781492` and double-click `Install.cmd`.
   Once, on a Steam Deck (made for it, not tried on one yet): the steps are on the loader's page.
3. Press Play in Steam. No launch options are needed.

Then press **Multiplayer** on the main menu to host a run, join a Steam friend, find a public game or join by address (port 47800).
Everyone needs the same mods that change the game; the window shows what differs. If something fails, look in `multiplayer-log.txt` in
Delver's folder.

**Playing with strangers:** what another game sends is loaded only as game things, so it can't run anything on your PC. But another
player can still crash your game or cheat.

## Building it

You need Windows, Delver 1.08, Git Bash and a JDK of 9 or later on the path (22 or later to upload). Scripts look for Delver in `C:\Program Files (x86)\Steam\steamapps\common\Delver`, and take `-GameDir` for anywhere else.

```powershell
powershell -ExecutionPolicy Bypass -File tools/make-test-copy.ps1    # builds, and makes a throwaway copy of the game in test\game
```
```bash
tools/run-pair.sh --fresh-coop "quit=60" "quit=50"                   # two games, a host and a joiner; logs in test/
```

## Where to read on

| | |
|---|---|
| [AGENTS.md](AGENTS.md) | For whoever changes this code, person or AI agent: the rules, how it fits together, how to test |
| [docs/HOW-IT-WORKS.md](docs/HOW-IT-WORKS.md) | Everything it does and does not do, settings and keys, and how the code is laid out |
| [docs/RULES.md](docs/RULES.md) | How a co-op run plays, and why |
| [docs/STATUS.md](docs/STATUS.md), [docs/LESSONS.md](docs/LESSONS.md) | What is tested and what is not; what cost time once |
| [workshop/UPLOAD.md](workshop/UPLOAD.md) | Putting a new version on the Workshop |
| [CHANGELOG.md](CHANGELOG.md) | What changed |

## The other Delver mods

| Repository | What it is |
|---|---|
| [delver-mod-loader](https://github.com/harminoff/delver-mod-loader) | Runs code mods, and puts their tools in the game. All the others need it. |
| [delver-texture-mods](https://github.com/harminoff/delver-texture-mods) | Delver HD: light, water, lava and solid things; Minecraft packs made into Delver ones. |
| [doom-delver](https://github.com/harminoff/doom-delver) | Doom maps, converted and played in Delver. |
| [DelverDiorama](https://github.com/harminoff/DelverDiorama) | Delver seen from above, in 2.5D. |
| [delver-floors](https://github.com/harminoff/delver-floors) | Delver: Expeditions: an outdoor adventure, and dungeons of stacked floors. |

## Licence

There is no open-source licence on this repository yet, so ordinary copyright applies: read it, build it and play it, but ask before
putting any of it in something you publish.

The back views of monsters in `mod/DelverMultiplayer/backs` are drawn after the pictures in Delver, whose art stays Priority Interrupt's.

Delver is by Priority Interrupt; this is an unofficial fan mod, and needs your own copy of the game. No game code is in here.
