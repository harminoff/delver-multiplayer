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

The main menu and the pause menu each have a Multiplayer button. Everything is done from its window:

  Host a co-op run       opens your waiting room for a new run; once a run is saved the button
                         reads Continue the co-op run
  Host a new run         shown beside Continue: starts afresh (the saved run is moved to
                         save\coop-old-<date>, not deleted)
  Join a Steam friend    lists your Steam friends who are hosting right now; press Join beside one
  Find a public game     lists runs anyone can join, waiting rooms first; press Join beside one
  Join (by address)      type the host's address and press Join; it is remembered for next time
  Leave / End the session  the joiner leaves, or the host ends the session and the run is saved; both go
                         back to the main menu
  Your player            the figure your partner sees you as (nine of the game's own, from the thief to
                         the skeleton), whether names show over heads, and your name (your Steam name
                         when Steam is running)

The waiting room shows both of you and how each looks. The host can tick Public, to let anyone on Steam
find and join the run (they see the host's Steam name; the choice is remembered), invite an online Steam
friend, remove the player in it or close it; the joiner ticks Ready, and the host's Start the run starts the
run in both games at once. Back leaves the room open.

Hosting or joining from inside a single-player game saves and leaves that game first, as Quit does. A line at
the top of the window and at the foot of the main menu says what is going on, such as "Connecting..." or why
a join failed. What you choose is kept in multiplayer-settings.txt in Delver's folder.

To find each other you need to be Steam friends, both with Steam running. One of you hosts; the other opens
Join a Steam friend and picks them: no addresses, no ports. The host can also invite a friend from the
waiting room, or from Steam itself (Shift+Tab, then the friends list). Unless the host ticks Public, only
Steam friends can join each other.

Without Steam, or on a LAN: type the host's address (and :port if not 47800) into the window and press Join.

Keys, if you prefer them:

  F9         host the co-op run            Shift+F9   host a new co-op run
  F10        join the newest hosting friend (without Steam: the address on the first line of
             multiplayer-join.txt in Delver's folder)
  F11        leave, or end the session     F7         the next figure

If joining fails, send us multiplayer-log.txt and modloader-log.txt from Delver's folder.

A new player can join until the party goes below the camp; someone who was in the run can rejoin any time.

PLAYING WITH STRANGERS

Code mods are not sandboxed: they run with the same access to your PC as the game. In co-op, what the
other game sends is loaded only as game things (levels, items, characters): a stranger's game can't run
anything on yours. But a partner can still crash your game or cheat, so keep your important runs for
friends.

KNOWN LIMITS

- Two players only. Windows only (the setup line uses the Java that comes with Delver on Windows).
- Joining through Steam has been tested on one PC only so far; a first try between two PCs, or with a
  stranger's public run, may fail. If it does, send us multiplayer-log.txt and modloader-log.txt from
  Delver's folder.
- Monsters and loot are as in single player: nothing is tuned for two players yet.
- The run is saved on the host's PC. When the host leaves, the session ends for both of you.
- If the host's game crashes, an item the joiner picked up since the last level change can exist twice.
- In a public game, Remove keeps a player out of that waiting room only; there is no block list or chat.
- A partner on an older version of the mod (0.3.2 or before) is drawn as a thief.
- Monsters' back views come with the mod for the game's own art. With a texture mod they are worked out
  from its art instead, so some look rough. There are no side views.

UNINSTALLING

Take the line out of Delver's launch options and unsubscribe. To take the code mod loader out of
delver.jar as well: right-click Delver > Properties > Installed Files > Verify integrity of game files
(keep it if you use Delver HD). Or, in a command window:

  "<Delver's folder>\jre-x64-windows\bin\java.exe" -jar "<this folder>\setup\DelverMultiplayerSetup.jar" uninstall

which puts delver.jar.original back ("check" in place of "uninstall" says what it would do and changes
nothing).
