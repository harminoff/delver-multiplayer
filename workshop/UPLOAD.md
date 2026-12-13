# Putting Delver Multiplayer on the Steam Workshop

Uploading is done with your own Steam account by `tools\upload-workshop.ps1`. Steam must be running and signed
in; the script asks for no name or password. Close Delver (and any test game) first: the uploader uses the Steam
library in DelvEdit.jar, which can't reach Steam while the game has it open. It needs a JDK 9 or newer on the
path. Commit before uploading, so what goes up is what's committed (the package says if it isn't).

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
room with Ben ready, the Your player page, a partner with their name over their head, and the window opened
from the pause menu. Every upload takes off the ones an earlier
upload put there and adds these, so the page shows exactly this folder. They are taken in the test copy with
`MenuTest`'s `shot` step at `size=1280:720`, with invented player names (Ava and Ben) and Steam off: no Steam
name, address or id is in them. Keep it that way: a picture of the friends list shows real Steam names and does
not belong here. The game's Steam library (steamworks4j 1.6.0) has no call for these pictures, so the uploader
makes that one call straight to the `steam_api64.dll` the library loads; it needs Java 22 or later.

The item is public since 0.3.3 (`-Visibility public`); an upload without `-Visibility` leaves it as it is.

## Test it as a subscriber (item still friends-only)

1. Move `mods\DelverMultiplayer` out of the real game's mods folder if it is there (both copies would start; the
   setup warns about it).
2. Subscribe to the item and let Steam download it.
3. If Delver HD's launch line is in Delver's launch options, leave it: it already puts the loader in. Otherwise
   paste the line from the item's page (it has the id in it). Start Delver from Steam.
   - It starts with no window in between.
   - `multiplayer-setup-log.txt` in Delver's folder says what the setup did (with Delver HD's line it isn't
     written, as our setup doesn't run).
   - `modloader-log.txt` says `Loaded code from ...\steamapps\workshop\content\249630\<id>\java` and
     `Started delvermp.Main`.
4. With your friend: one presses F9, the other F10 (see "What the friend does").

## Updating later

1. Add a `## <version> (<date>)` heading at the top of `CHANGELOG.md` and write the change notes for Steam in
   `workshop\changenotes.txt`. Commit.
2. `.\tools\upload-workshop.ps1` (add `-NoDescription` to leave the page's text alone).
3. Players do nothing: Steam updates the item, and the launch line stays the same.

`-Visibility public` (or `friends`, `private`) on any upload changes who sees the item; without it, it stays.

## What the friend does

1. Owns Delver on Steam, and is your Steam friend (a friends-only item is shown only to them).
2. Opens the item's page from the link you send and subscribes.
3. Pastes the launch options line from the page (or nothing, if they use Delver HD's line), and starts Delver.
4. To join (until the Steam networking is in): writes your address on the first line of
   `multiplayer-join.txt` in Delver's folder, and presses F10 once you have pressed F9. Your PC must be
   reachable on TCP port 47800.
