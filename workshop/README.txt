;; The players' README.txt, put into the Workshop item by tools\package-workshop.ps1. Lines starting with ";;"
;; are left out; {ITEM_ID} becomes the item's id. Keep it in step with workshop\description.txt.
Delver Multiplayer
==================

Two-player co-op for Delver: you and a friend in the same dungeon, in the same run. The host's game runs
the world; both of you fight the same monsters, share the loot (first come; gold split evenly;
experience for your own kills), take the stairs together, and revive each other. At zero health you are
knocked down with 16 seconds on the clock (2 less each further time) and can crawl; your partner stands
over you and holds Use for 3 seconds. Out of time, you watch your partner and are back beside them on the
next floor. Each of you starts the run with a new character, and the run is saved
on the host's PC in save slots of its own. Your single-player saves are never touched.

An early test release: two players only, Windows, and BOTH players need this mod.

SETTING IT UP (both players)

1. Subscribe to the mod on the Steam Workshop.
2. In Steam: right-click Delver > Properties > General > Launch Options, and paste this one line:

     "C:\Program Files (x86)\Steam\steamapps\common\Delver\jre-x64-windows\bin\javaw.exe" -jar "C:\Program Files (x86)\Steam\steamapps\workshop\content\249630\{ITEM_ID}\setup\DelverMultiplayerSetup.jar" launch %command%

   That is for Steam's usual folder. If Delver is in another Steam library (say D:\SteamLibrary), put
   that folder in place of C:\Program Files (x86)\Steam, in both places, and keep the quotes.

   If you already use Delver HD's launch line, you need nothing more: it puts in the same code mod loader.

Each time you start Delver from Steam, the setup checks in a moment that the game can run code mods (and
puts that right after a Delver update), then starts the game. What it did last is in
multiplayer-setup-log.txt in Delver's folder; if something goes wrong it says so in a small window, and
the game starts anyway.

PLAYING

  F9         host the co-op run (go on with the saved one, or start one with a new character)
  Shift+F9   host a new co-op run (the saved one is moved to save\coop-old-<date>, not deleted)
  F10        join the host's co-op run
  F11        leave (joiner), or end the session and save the run (host)
  F7         choose how your partner sees you: the next of nine of the game's monsters, from the thief
             to the skeleton (on the main menu or in a game; your partner sees the change at once)

F9, F10 and F11 work from the main menu or from inside a single-player game, which is saved and left first.
Your partner's name is shown over their head. Your F7 choice is kept in multiplayer-settings.txt in Delver's
folder; put the line nametags=off in it to hide names.

The main menu and the pause menu each have a Multiplayer button. It opens a menu that does everything the
keys do (host, join, leave) and holds your name, your figure and the name-tag switch.

To find each other you need to be Steam friends, both with Steam running. The host chooses Host a co-op run
(or presses F9); the joiner chooses Join a Steam friend and picks the host from the list (or presses F10): no addresses, no ports. The host can also invite a friend
from Steam itself: press Shift+Tab once hosting and use the friends list. Only Steam friends can join each other.

Without Steam, or on a LAN: type the host's address (and :port if not 47800) into the Multiplayer menu and
press Join. (An address on the first line of multiplayer-join.txt in Delver's folder still works with F10.)

If joining fails, send us multiplayer-log.txt and modloader-log.txt from Delver's folder.

A new player can join until the party goes below the camp; someone who was in the run can rejoin any time.

PLAY WITH FRIENDS

Code mods are not sandboxed: they run with the same access to your PC as the game. In co-op, each game
trusts what the other sends. Play with people you trust.

KNOWN LIMITS

Arrows, thrown items and bombs in flight aren't shared until they land. The joiner doesn't see monsters'
missiles or status effects. Teleport traps move only the host. A partner on an older version of the mod
is drawn as a thief. Monsters' back views come with the mod for the game's own art; with a texture
mod they are worked out from its art, so some look rough. The way out of the dungeon isn't held for the party the way stairs are.

UNINSTALLING

Take the line out of Delver's launch options and unsubscribe. To take the code mod loader out of
delver.jar as well: right-click Delver > Properties > Installed Files > Verify integrity of game files
(keep it if you use Delver HD). Or, in a command window:

  "<Delver's folder>\jre-x64-windows\bin\java.exe" -jar "<this folder>\setup\DelverMultiplayerSetup.jar" uninstall

which puts delver.jar.original back ("check" in place of "uninstall" says what it would do and changes
nothing).
