# Putting Delver Multiplayer on the Steam Workshop

Uploading is done with your own Steam account by `tools\upload-workshop.ps1`. Steam must be running and signed
in; the script asks for no name or password. Close Delver (and any test game) first: the uploader uses the Steam
library in DelvEdit.jar, which can't reach Steam while the game has it open. It needs a JDK 9 or newer on the
path. Commit before uploading, so what goes up is what's committed (the package says if it isn't).

## Harminoff's Mod Loader

The page and the players' README send players to the loader's installer, so both need its Workshop id. Put the number,
and nothing else, in `workshop\loader-id.txt` once the loader's item exists, and commit it: the scripts put it in place
of `{LOADER_ID}` in the description, the change notes and `README.txt`. While the file is empty the package can be made
for trying (it warns), and `upload-workshop.ps1` refuses to upload.

After the upload, list the loader as a required item of this one, with the loader repository's `tools\workshop\SetRequired`.

`setup\DelverMultiplayerSetup.jar` stays in the item for good, at that place: the launch options of everyone set up before
0.6.2 name it, and without it their Delver does not start. The package script fails when it is not there.

## First upload

```powershell
.\tools\package-workshop.ps1                 # builds and checks dist\Workshop\DelverMultiplayer
.\tools\upload-workshop.ps1 -Plan            # what would be sent; asks Steam nothing
.\tools\upload-workshop.ps1 -Check -Create   # Steam answers; nothing is made or uploaded
.\tools\upload-workshop.ps1 -Create          # makes the item, FRIENDS-ONLY, and uploads it
```

`-Create` builds the folder afresh, makes a new item, writes its id into the folder's `modInfo.json`, puts the
id into `README.txt` and the description (`{ITEM_ID}`), and uploads with `workshop\description.txt` and
`workshop\changenotes.txt`. It copies `modInfo.json` to `mod\DelverMultiplayer\modInfo.json`: **commit that**,
so every later upload updates the same item. If Steam says the Workshop agreement is to be accepted, accept it
on the page it names and run `.\tools\upload-workshop.ps1` (no `-Create`).

The preview is `workshop\modPreview.png`: the title picture, 800 by 800: two players' screens from one moment of a test game, each showing the other, one above the other, with DELVER MULTIPLAYER across the join in letters drawn for it (the tools want it square and under 1 MB). It was put together outside the repository from a picture of the two game windows; to make another, take both screens with `size=800:400,shot=DIR`. If the file is missing, `java tools\workshop\MakePreview.java workshop\modPreview.png` draws a stand-in.

The pictures beside the preview on the item's page are `workshop\screenshots\screenshot-*.png`, in name order:
the main menu with its Multiplayer button, the Multiplayer window (with Find a public game), the host's waiting
room with eight players ready, the Your player page, eight players together on the first floor with their
names over their heads, and the window opened from the pause menu while hosting eight. Every upload takes off the ones an earlier
upload put there and adds these, so the page shows exactly this folder. They are taken in the test copy with
`MenuTest`'s `shot` step at `size=1280:720`, with invented player names (Ava and Ben) and Steam off: no Steam
name, address or id is in them. Keep it that way: a picture of the friends list shows real Steam names and does
not belong here. The game's Steam library (steamworks4j 1.6.0) has no call for these pictures, so the uploader
makes that one call straight to the `steam_api64.dll` the library loads; it needs Java 22 or later.

The three eight-player pictures (0.4.0) came from `tools/run-party.sh` with Steam off, each joiner joining
through the menu and ticking Ready, and the host given `party=8,size=1280:720,plaza,clear,face=0,shot=DIR`
with `menu=` steps for `Host a co-op run`, `shot`, `Start the run`, then `pause`, `open`, `shot`. Each joiner
had `figure=NAME,spot=DX:DY,face=180`: a row at DX 2 and 3 (DY -1, 0, 1) and two further back at DX 4 to 6,
so that every one of the seven shows. Run once with `--fresh-coop` and `descend=55` on the host to go down to
Dungeon 1, then again without either to continue the run there, moving joiners until nobody hides anybody.
The party picture is one of the host's `DIR` pictures.

The item is public since 0.3.3 (`-Visibility public`); an upload without `-Visibility` leaves it as it is.

## Test it as a subscriber (item still friends-only)

1. Move `mods\DelverMultiplayer` out of the real game's mods folder if it is there (both copies would start; the
   setup warns about it).
2. Subscribe to the item and let Steam download it.
3. Subscribe to Harminoff's Mod Loader too and run its `Install.cmd`. (With this mod's or Delver HD's old launch line in
   Delver's launch options that is not needed: the line puts the older loader in.) Start Delver from Steam.
   - It starts with no window in between.
   - `multiplayer-setup-log.txt` in Delver's folder is written only with this mod's old launch line, and says what the
     setup did.
   - `modloader-log.txt` says `Loaded code from ...\steamapps\workshop\content\249630\<id>\java` and
     `Started delvermp.Main`.
4. With your friend: one presses F9, the other F10 (see "What the friend does").

## Updating later

1. Add a `## <version> (<date>)` heading at the top of `CHANGELOG.md` and write the change notes for Steam in
   `workshop\changenotes.txt`. Commit.
2. `.\tools\upload-workshop.ps1` (add `-NoDescription` to leave the page's text alone).
3. Players do nothing: Steam updates the item, and an old launch line goes on working.

`-Visibility public` (or `friends`, `private`) on any upload changes who sees the item; without it, it stays.

## What the friend does

1. Owns Delver on Steam, and is your Steam friend (a friends-only item is shown only to them).
2. Opens the item's page from the link you send and subscribes.
3. Subscribes to Harminoff's Mod Loader, runs its installer once (as the page says) and starts Delver. Someone set up
   before 0.6.2 does nothing.
4. To join: Multiplayer on the main menu, then Join a Steam friend, once you host.
