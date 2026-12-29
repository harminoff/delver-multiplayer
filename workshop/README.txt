;; The players' README.txt, put into the Workshop item by tools\package-workshop.ps1. Lines starting with ";;"
;; are left out; {ITEM_ID} becomes the item's id and {LOADER_ID} that of Harminoff's Mod Loader. Keep it in step with workshop\description.txt.
Delver Multiplayer
==================

Co-op for Delver, for two players or many: you and your friends in the same dungeon, in the same run.
The host's game runs the world; all of you fight the same monsters, share the loot (first come; gold
is its finder's, and you can give each other some; experience for your own kills), take the stairs together, and revive each other. At zero
health you are knocked down with 16 seconds on the clock (2 less each further time) and can crawl; another
player stands over you and holds Use for 3 seconds. Out of time, you watch the others (attack switches
between them) and are back beside them on the next floor. If you carried the orb, it drops where you fell (or where you stood, if you leave) for the others to take. Each of you starts the run with a new character, and the run is saved on the
host's PC in save slots of its own. Your single-player saves are never touched.

The more of you there are, the tougher the monsters: half as much health again for each player beyond
the first (x1.5 for two, x2.5 for four, x4.5 for eight), and experience to match. They hit as hard as
ever, and there are as many as ever. A host playing the run alone meets them as in single player.

NEW IN 0.7.0: no more limit of eight players. The host chooses how many the run takes, and the mod sets
no limit of its own (a Steam lobby holds 250). How many play well depends on the host's PC and connection.

An early test release: EVERY player needs this mod, on the same version: 0.7.0 does not
play with 0.6.2 or older. If a friend cannot join, check that Steam has updated the mod for both of you.

SETTING IT UP (every player)

Already set up, with this mod's launch line or Delver HD's? Do nothing: all still works.

New here? Once, for all our mods:

1. Subscribe on the Steam Workshop to this mod and to Harminoff's Mod Loader, which Steam offers with it:
   https://steamcommunity.com/sharedfiles/filedetails/?id={LOADER_ID}
2. On Windows: in Steam, right-click Delver > Manage > Browse local files. Click steamapps in the address
   bar, open workshop > content > 249630 > {LOADER_ID} and double-click Install.cmd.
   On a Steam Deck (made to run there through Proton, but not tried yet): in Delver's Properties >
   Compatibility, force the current stable Proton. Then, in Desktop Mode, paste this in Konsole:

     bash ~/.local/share/Steam/steamapps/workshop/content/249630/{LOADER_ID}/install.sh

3. Press Play in Steam. No launch options, no other program.

You do not need Delver HD or any other mod.

THE OLD LAUNCH LINE

Before 0.6.2 this mod was set up with a line in Delver's launch options that runs
setup\DelverMultiplayerSetup.jar in this folder. It goes on working, and that file stays here for it. Once
you have run the loader's installer you may take the line out; until then leave it, as it is what lets the
game run code mods. What it did last is in multiplayer-setup-log.txt in Delver's folder. With the loader in,
it changes nothing and only starts the game.

Never unsubscribe with the line still there: Delver would not start from Steam. Take it out first.

If you used Delver HD and then switched it off, its screen filter is still named in the game's options.
This mod then draws the game without a filter (without it the game paints everything black and
magenta); choose another in Options > Graphics if you like.

PLAYING

The main menu and the pause menu each have a Multiplayer button. Everything is done from its window:

  Host a co-op run       opens your waiting room for a new run; once a run is saved the button
                         reads Continue the co-op run
  Host a new run         shown beside Continue: starts afresh (the saved run is moved to
                         save\coop-old-<date>, not deleted)
  Join a Steam friend    lists your Steam friends who are hosting right now; press Join beside one
  Find a public game     lists runs anyone can join, waiting rooms first; press Join beside one
  Join (by address)      type the host's address and press Join; it is remembered for next time
  Leave / End the session  a joiner leaves (the others play on), or the host ends the session for
                         everyone and the run is saved; both go back to the main menu
  Fewer / More           host: how many players the run takes (four to begin with; larger steps past eight);
                         in the waiting room, and on this page from the pause menu while hosting a run
  Mods                   your mods: those that change the game with a tick box each, to switch them on
                         or off before a run (some take effect only when Delver starts again, and the
                         window says so), and those only for you (pictures, sound)
  Your player            the figure the others see you as (nine of the game's own, from the thief to
                         the skeleton), whether names show over heads, whether quick messages are
                         on, Show ping while playing (a small panel with frames a second, the round
                         trip to each player and what goes up and down), and your name (your Steam
                         name when Steam is running)

The waiting room shows everyone in it, how each looks, and a line such as "3 of 4 players". The host sets
the number of players with Fewer and More (never fewer than are already in; the choice is remembered), and
can tick Public, to let anyone on Steam find and join the run (they see the host's Steam name; the choice
is remembered), invite online Steam friends, remove a player or close the room. Each guest ticks Ready,
and the host's Start the run, once everyone is ready, starts the run in every game at once. Someone who
comes when the room or the run is full is told "The party is full". Back leaves the room open.

Hosting or joining from inside a single-player game saves and leaves that game first, as Quit does. A line at
the top of the window and at the foot of the main menu says what is going on, such as "Connecting..." or why
a join failed. What you choose is kept in multiplayer-settings.txt in Delver's folder.

To find each other you need to be Steam friends, with Steam running. One of you hosts; the others open
Join a Steam friend and pick them: no addresses, no ports. The host can also invite a friend from the
waiting room, or from Steam itself (Shift+Tab, then the friends list). Unless the host ticks Public, only
Steam friends can join each other.

Without Steam, or on a LAN: type the host's address (and :port if not 47800) into the window and press Join.

Keys, if you prefer them:

  F9         host the co-op run            Shift+F9   host a new co-op run
  F10        join the newest hosting friend (without Steam: the address on the first line of
             multiplayer-join.txt in Delver's folder)
  F11        leave, or end the session     F7         the next figure

With a controller: the Multiplayer button is the last on the main menu's way down, after Options, and just
above Quit on the pause menu. Everything in the window can be reached; the one chosen is lit, the select
button presses it, and the button that opens your inventory goes back a page. Typing (an address, a name)
needs a keyboard: on a Steam Deck choose the field, then press Steam + X for the one on the screen.

If joining fails, send us multiplayer-log.txt and modloader-log.txt from Delver's folder.

IN A RUN

  T, then 0              opens the Give gold page: choose how much, then who gets it. It is also in
                         the pause menu, under Multiplayer.
  T, then 1 to 9         says a quick message to everyone: 1 Thanks, 2 Over here, 3 Help, 4 Wait,
                         5 Let's go, 6 Yes, 7 No, 8 Sorry, 9 Take this. The others see who said it
                         and where they are. T again closes the list; while it is open the number
                         keys do not use the hotbar. If T is one of your key bindings another letter
                         is used: the tick box in Your player says which, and switches quick
                         messages off. Nothing typed is ever sent.
  The map                shows the other players, each in a colour of their own: a square on the
                         small map in the corner, or an arrow at its edge when they are further
                         off, and a square with their name on the whole map. A knocked-down player
                         flashes red.
  The stairs             take the party only when everyone has pressed Use on them and stayed
                         there. In the camp, press Use on the button beside the stairs. The line
                         on screen says who is waiting and what to do.
  Escape                 opens and closes the pause menu as in single player (the world does not
                         stop for the others), and goes back a page in the Multiplayer window.

SAME MODS FOR EVERYONE

Every player needs the same mods that change the game: mods with code, or with items, monsters, levels and
the like. Mods that only change pictures, textures or sound are only for the player who has them, and so
are Delver HD and this mod. If your mods differ from the host's, joining is refused and the window shows
the host's mods against yours, with what to do for each:

  Open page              a Workshop mod you lack, or have another version of: its Workshop page opens in
                         Steam, where you subscribe if you want it (the game never subscribes for you:
                         a Workshop mod can run code, so get only mods you trust)
  Switch on / Switch off  a mod you have switched off that the host uses, or one the host does not use
  Ask the host           a mod that is not on the Workshop: the host has to give it to you

Then restart Delver if the window says so, and join again. Steam's friends and public lists mark a run
that needs other mods. A co-op run remembers its mods, and the host is told when it is continued with
others.

A new player can join until the party goes below the camp; someone who was in the run can rejoin any time.
The stairs, and the way out, wait for every player who is not out; the line on screen names who is missing.

PLAYING WITH STRANGERS

Code mods are not sandboxed: they run with the same access to your PC as the game. In co-op, what the
other game sends is loaded only as game things (levels, items, characters): a stranger's game can't run
anything on yours. But another player can still crash your game or cheat, so keep your important runs for
friends.

KNOWN LIMITS

- Co-op only, and the whole party is always on one floor. Bombs and thrown potions
  hurt the other players; swords, arrows and spells do not.
- Made for Windows, and to run on a Steam Deck through Proton, which has not been tried yet. It does not run on
  the Linux Delver.
- Tested on one PC with up to ten games, and with up to 160 pretend players that only walk about. More
  than four people have not played a whole run together that we know of.
- What is new in 0.7.0 has been tested on one PC only. If something fails, send us multiplayer-log.txt
  and modloader-log.txt from Delver's folder.
- How much tougher the monsters get is a first guess. Their numbers and the loot are as in single player.
- The run is saved on the host's PC. When the host leaves, the session ends for everyone.
- If the host's game crashes, an item a joiner picked up since the last level change can exist twice.
- In a public game, Remove keeps a player out of that waiting room only; there is no block list.
- There is no typed chat, only the nine quick messages, and no way to mute one player's. A gamepad
  cannot open the quick message list.
- A knocked-down or out player has no Escape, map or inventory until they are back.
- Monsters' back views come with the mod for the game's own art. With a texture mod they are worked out
  from its art instead, so some look rough. There are no side views.

UNINSTALLING

If this mod's old line is in Delver's launch options, take it out first. Then unsubscribe. The page of
Harminoff's Mod Loader says how to take the loader out; keep it if you use other mods of ours.

If you used the old line, the loader is in delver.jar as well: right-click Delver > Properties > Installed
Files > Verify integrity of game files puts the game's own back. Or, in a command window:

  "<Delver's folder>\jre-x64-windows\bin\java.exe" -jar "<this folder>\setup\DelverMultiplayerSetup.jar" uninstall

which puts delver.jar.original back ("check" in place of "uninstall" says what it would do and changes
nothing).
