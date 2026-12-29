# Changelog

The first `## ` heading is the version `tools\package-workshop.ps1` puts in the Workshop item's `version.txt`.
For each upload, add a heading here and write the change notes for Steam in `workshop\changenotes.txt`.

## 0.7.0 (2026-12-29)

**Everyone needs 0.7.0**: it does not play with 0.6.2 or older (protocol 7). Saved runs, and how each player set the mod up,
stay as they are. (Uploaded twice that day: the first upload still had the limit of eight.)

- **No limit of eight players any more.** The host chooses how many a run takes (four until it does), and the mod sets no
  limit of its own: 250 is what a Steam lobby has room for (`Session.MAX_PLAYERS`). Fewer and More go one at a time to eight,
  then in larger steps. The waiting room and the Give gold page show eight players at a time, with Next for more; long
  lists of names say how many more there are; the ping panel shows the eight slowest. The rule for monsters is as it was:
  half as much health again for each player beyond the first, so x8.5 with 16 and x32.5 with 64.
- Fixed: with several guests, those who came to the host's side all stood on one tile. Each now gets one of their own.
- The log says how well a shared run is running: every half a minute, lines beginning "measure:" with frames a second,
  each player's round trip, the longest wait for a player's position, and what was sent and what it was about. Players
  are named there by number only.
- Hosting uses up less memory: over Steam a message to every player is compressed once, not once for each, and the
  packets' buffers are used again. In a test with four games and up to 200 monsters the host's use fell by some 65 to
  85% after the players had come in.
- **Show ping while playing**, a tick box on the Your player page (off unless ticked): a small panel under the small map
  with frames a second, the round trip to each player (a guest sees the host's), how late they are when they are, and what
  goes up and down.
- The host sends each player what is near them, not everything in the level to everyone: what is further than they can see
  goes only with the whole list, now every five seconds and not every second. In a maze of 101 by 101 tiles with 300
  monsters and eight players in parts of their own, the host's sending fell from about 400 KB a second to about 100, and
  each guest's share from 57 to 14. With everyone in one place it halved.
- In Custom Game's levels of floors height counts too: what is more than a few floors above or below, or further off than 18
  tiles, is sent four times a second and not twenty. With eight players on eight floors of a Layered Maze (16 floors, some
  300 monsters and 3,400 things) the host sends about 185 KB a second and each guest gets about 27; before this, 500 and
  up to 90. (With everything said short, below: some 40, and 5.)
- Where the other players are and what they shoot goes by distance too: a player further off than 18 tiles is told to you
  some seven times a second, one further than you can see twice (the map shows them so), and arrows, spells and explosions
  only when you could see or hear them. One that flies into your sight appears then.
- How the monsters, doors, breakables, traps and items stand, and where the players are, is said in far fewer bytes: only
  what changed since that player was last told. With eight
  players on eight floors of that Layered Maze the host now sends 40 to 43 KB a second, and some 5 to each guest.
- What older versions of the mod needed is gone from it: each game took care not to say, or to guess at, what another
  version might not know. Games of different versions now simply do not play together, and say so.
- Fixed: when the last guest had left and someone joined again on the same floor (the same friend after a lost connection,
  say), doors, breakables, buttons, traps and corpses were no longer shared with them until the next floor.
- No long stop as a big level begins: the host's game worked out the ways through the level again for every player, and now
  works them out once, for all of them. That also takes far less memory: 14 MB less for each player in that Layered Maze.
  In the big maze the host stood still for 10 seconds more after loading, and now does not; in a Dungeon 1 with four
  players the longest stop fell from 168 to 43 ms.
- A long run with a lot in flight no longer fills the memory: the game keeps a list of spare numbers for its sums that only
  ever grew, and while playing with others it is now emptied when it gets long.
- By address, a message goes out in one piece: before, its length went one byte at a time.
- Tested with two to ten games on one PC, a waiting room of 21 and a maze with 161 (pretend players but for the host), some with a made-up delay on the way: not between two PCs.
  Over Steam only as far as one PC goes: the lobby is made, and another game finds it in its lists.

## 0.6.2 (2026-12-26)

Plays with 0.5.0 to 0.6.1 (protocol 6). A player who is set up already need do nothing.

- New players set up with Harminoff's Mod Loader, a Workshop item of its own: its installer is run once, for all our
  mods, and nothing goes in Delver's launch options. The page and the players' README say how, on Windows and on Steam
  Deck (made to run there through Proton; not tried yet).
- The old launch line goes on working, and `setup\DelverMultiplayerSetup.jar` stays where it names it. When the new
  loader is in (`delver.l4j.ini` starts it) the setup leaves `delver.jar` as the game made it; when that file names a jar
  that is gone, which can keep Delver from starting, it says so.
- The Multiplayer window works with a controller. The main menu's Multiplayer button is on the way down with the D-pad
  or stick (it was for the mouse only); the address and name fields can be come to; tick boxes and fields show when they
  are chosen; B goes back a page rather than closing the window; and what is chosen stays chosen when the page changes
  under it.
- Fixed: with a controller, a press after going to a page with fewer buttons could stop the game.
- Fixed: with a controller, a press in a menu could count twice while other players were connected.
- Tried with controller presses made by the test helper, in one and two games on one PC: not with a real controller, and
  not on a Steam Deck.

## 0.6.1 (2026-12-18)

Plays with 0.5.0 to 0.6.0 (protocol 6).

- The pause menu keeps Quit at the bottom: the Multiplayer button goes just above it, so Quit stays last with other
  mods' buttons there too (Delver HD, Delver: Expeditions).
- Delver: Expeditions (the Custom Game mod, 0.3.1 or later) now makes a new co-op run one of its levels of floors when
  the last game its host began from the menu was a Custom Game.

## 0.6.0 (2026-12-17)

Plays with 0.5.0 to 0.5.3 (protocol 6) in the normal dungeon.

- The orb is never lost with a player. A player carrying it who runs out of time puts it down where they fell, and one
  who leaves, or whose game closes, leaves it where they stood (it is taken out of the character kept for them), so
  another player can take it on. Before, it stayed in their pack and nobody else could finish the run. A player who is
  only knocked down keeps it. The carrier's own game needs 0.6.0 for the first; the host for the second.
- Custom Game's levels (Workshop item 3857804938, version 0.2.0 or later): its pit, maze and stacked dungeon are many
  floors in one level, and a co-op run can now be played in one when its host has a style chosen in Custom Game's menu.
  Players see each other on other floors, monsters go for the players on their own floor, the level's door is the way out,
  and a player who is out is back when the party reaches a floor it has not been on. Every player needs both mods and
  0.6.0: a guest with an older version is told so and let go. Without Custom Game nothing changes.
- Tried with two and three games on one PC. Not over Steam.

## 0.5.3 (2026-12-16)

From what friends of the owner reported after playing. Plays with 0.5.0 to 0.5.2 (protocol 6).

- Gold belongs to whoever picks it up. Before, the host's game split every find evenly, which players took for a
  fault. The host's game decides, so the host needs 0.5.3; with an older host gold is still split.
- Giving gold: the Multiplayer window has a Give gold page during a run (pause menu, Multiplayer, Give gold, or T
  then 0). Less and More choose how much, up to all of it, and each other player has a button. Both players are
  told. It works from anywhere on the floor. The giver needs 0.5.3, and so does the host: with an older host the
  gold comes back after eight seconds, with a line that says why. A player with an older version can be given
  gold, but their game says it was found.
- A pressure plate someone stands or walks on no longer sounds over and over for the guests. The plate trembles
  under whoever is on it, and the host told the guests of every tremble as if it had been pressed again. Now they
  are told when it goes down and when it is all the way up. Only the host needs 0.5.3.
- The hit sound no longer repeats for the host after a guest steps on a spider's egg (a cocoon). The egg broke a
  second time in the guest's own game and left a puddle only that game had; a monster in it was slowed there anew
  every frame, and the host's game took each one for a hit: it played the sound, and held the monster up. A
  breakable now breaks in a guest's game only when the host says so, a guest's game no longer sends what a puddle
  does to a monster, and a host takes more of an effect a monster already has without a hit. A host with 0.5.3 is
  enough to stop the sound; the guest needs it too for the egg to break once.
- The web a spider's egg leaves on the floor is there for the guests too, and slows them while they stand in it,
  as it does the host. Before, they neither saw nor felt it. Each guest needs 0.5.3 for this; the host does not.
- Burning furniture and doors show the same flames in every game. Each game used to toss its own coin for whether
  a thing caught fire: guests saw no flames on what the host set alight, and saw flames on what they set alight
  themselves that nobody else had, which also wore the thing down for the host. Now the host's world decides what
  burns and everyone is shown it, and a guest's fire sets the host's furniture alight too. The host and each guest
  need 0.5.3 for this; with an older version on either side it is as it was. Burning things burn whoever stands in
  them, guests too.
- The flames a Fire Bomb scatters over the floor are seen by everyone. Only the player who threw it saw them. They
  burn every player who stands in them. The
  game that threw it and each game that watches need 0.5.3, and the host for a guest's bomb to reach other guests.
- A guest can lower the pillar with the key on it in the spider pit, by walking into it as the host does. The host's
  game saw a guest standing on top of a moving block, but not one pushing against its side. This goes for every
  block that starts when a player walks into it. Only the host needs 0.5.3. The pit's three spider ambushes were tried too, with a guest
  alone at each: they already went off in 0.5.2. The big one, six spiders at the door beside the way in, comes
  five seconds after someone walks past, and only once.
- Corpses are the same in every game. A corpse takes a few blows, or fire or an explosion, and bursts; each game
  counted only its own player's, so one burst for one player and lay whole for the others. Now the host's world
  counts everyone's: a corpse is struck, pushed about, burns and bursts in all games together, for a player who
  joins later too. A corpse that rises again leaves every game. The host and each guest need 0.5.3; with an older
  version on either side that guest's corpses are their own, as before. A burning corpse burns the guests who stand
  in its flames too, not only the host.
- Bombs and thrown potions hurt the other players. One that hits a player goes off on them (a potion) or drops at
  their feet (a bomb with its fuse), and its blast hurts and pushes whoever is near, with the potion's effect: poison,
  paralysis, or a healing potion's healing. A bomb that goes off in the hand hurts those beside it too. It is the
  damage the thrower would take; it can knock a player down. Swords, arrows, wands and other thrown things still
  do nothing to other players. The host's bombs hurt guests of any version when the host has 0.5.3; a guest's bomb
  hurts each player who has 0.5.3 (for another guest to be shown it, the host passes it on in every version).
- A player who is out hears what is round the player they watch. The game goes by where the body lies, so once the
  party was about twelve tiles away its fights, doors and monsters were silent. Sounds near the body are no longer
  heard. Running water is still heard from the body. Only the player who is out needs 0.5.3.
- That a player is out is said once, when their time runs out. It was said again every fifteen seconds until the next
  floor, to the player who was out and to everyone else. Each player needs 0.5.3 for their own screen.
- The view of a player who is out is steady. It chased the watched player's place as it arrived, twenty times a
  second, turned with every glance of theirs, and jumped from side to side along walls. Now it glides after them.
  The other players' figures walk more evenly too. Only the player who watches needs 0.5.3.
- A player who is out can choose whom to watch: attack (left click, its key, or a gamepad's attack) goes on to the
  next standing player on the floor, round and round. A line says so when there is someone else to watch. What is
  heard goes with the view. When the player watched goes down, the view goes to the nearest one, as before. Only
  the player who is out needs 0.5.3.
- A guest's orb opens the way out of the dungeon. In most runs the way out is a door in the wall, not stairs, and
  the party rule knew only stairs: at the door the host was told the orb was missing, and a guest who carried it
  went to the ending alone. Now the door waits for the party like any stairs, whoever has the orb. The host needs
  0.5.3; a guest with an older version counts as at the door when standing close to it, and should not press Use on
  it with the orb in the pack (their own game would still go out alone).
- One player finishing the game finishes it for the party. When someone has talked to the one who waits in the
  ending, every game goes to its win screen; before, only the talker's did. A guest keeps the win screen to its end
  when the host leaves first. Each player needs 0.5.3 for it, and the host too for a guest's talk to reach others.
- The first flame on a door is on the door. The game put it in the corner of the map, for the host as well.
- For testers: `burns`, `furniture=`, `faint`, `torch=`, `torchdoor`, `firebomb=`, `bombkind=`, `handbomb` and `beside=` set things alight and log what burns in each
  game (`BurnTest`).
- For testers: `corpses=T:N` makes corpses; `corpsehit=`, `corpsehack=`, `corpsepush=`, `corpseboom=`, `corpseburn` and
  `corpserise=` do things to them, and `corpselog` logs each game's (`CorpseTest`).
- For testers: `pit=T` takes both players to the spider pit, `pitwatch` logs what moves and comes there, `pitgo=` and
  `pitwalk=` put and walk a player, and `wiring` lists what sets off what in a level (`PitTest`).
- For testers: `sounds` counts the sounds a game starts and logs any that repeat, with what asked for them;
  `eggs=`, `break=`, `tread=`, `puddle=` and `pad=` set up the two faults above, and `chirp=` makes a sound by the other player and one by this one's body (`SoundTest`).
- For testers: `watchnext=T`, `watchclick=T` and `watchpad=T` press attack as its key, the mouse and a gamepad do.
- For testers: `talk=T` and host `toending=T` play the ending, `nodoor` leaves the door out to the game as before,
  `shake` logs how unsteady an out player's view is, and `winshot=FILE` takes a picture of the win screen.
- For testers: `say=T:0` opens the Give gold page; the page's buttons are `menu=` steps (`Less`, `More`,
  `Give to Ben`). The party loot script now checks that a pile is all its finder's.

## 0.5.2 (2026-12-14)

- No more black and magenta screen for a player who used Delver HD and then switched it off or unsubscribed.
  Delver HD's setup writes its screen filter (post_filter_HD) into the game's options, and the name stays
  there when Delver HD goes. The game makes a stand-in that paints magenta for a shader whose files it cannot
  find, and draws the whole picture through it: the level behind the main menu and every level played came out
  flat black and magenta. That is the game's own doing, with or without this mod, but it met two players of
  this mod on the day 0.5.1 came out. Now, when the game starts, if the filter named in the options is in no
  mod that is on, the game is drawn without a filter for that session (as the game's own "Off" in Options >
  Graphics), and `multiplayer-log.txt` says so. The options file is not changed, so Delver HD's filter is back
  when Delver HD is switched on again. Each game needs 0.5.2 for itself; it plays with 0.5.0 and 0.5.1
  (protocol 6).
- For testers: the option `keepfilter` leaves the options alone, to see the fault. The test copy's
  `options.txt` has no post-processing, which is why no test had shown this: put `"enablePostProcessing":
  true`, `"postProcessFilter": "post_filter_HD"` and `"fxaaEnabled"` into `test\game\save\options.txt` to
  try it.

## 0.5.1 (2026-12-14)

Fixes from the first game played between two PCs (over Steam, with a stranger from the public list), and what the
players asked for after it: each other on the map, a way to say simple things, the stairs rule holding in the
camp, and Escape. Plays with 0.5.0 (protocol 6), but each fix needs 0.5.1 where it says.

- A joiner opening a door, pressing a button or using a lever now does it in the host's game too. Before, a Use
  press from the keyboard never reached the mod: the game takes in a key press after the mod's frame and acts on
  it in the same frame. So the joiner's own game opened the door, the host's never did, and the door shut again
  on the joiner. The same held for the stairs and the way to ??? (the game took them alone) and for picking items
  up by Use (they were asked for after the fact). Now, while a shared level is played, a Use key press waits for
  the mod's next frame (a sixtieth of a second) so the mod sees it first. The joiner needs 0.5.1. A mouse button
  set to Use was never affected. A gamepad's Use waits in the same way (its list of button presses is held like
  the key's; tried through the game's own gamepad code, not with a real gamepad).
- The party leaves the camp only together. The camp's stairs down are opened by the button beside them, and a Use
  there lands on the button, not the stairs: the game went down at once, alone, whoever pressed it, and the others
  were pulled along. A Use on a button that opens stairs now counts as a Use on those stairs: that player waits
  there, and the party goes when everyone has done it. The host needs 0.5.1, and so does a joiner to be counted
  as waiting (an older joiner's press is held back and nothing happens: from reading the code, not run).
- A backstop for the stairs rule: if anything else tries to change floor while others are connected and the
  party has not agreed to it, the game stays in the level and that player waits at the stairs instead (the log
  says HELD BACK). The game has by then put the level aside, so its music starts again and torches' flames and
  sounds in flight stay out until the next floor: this is for what gets past the rule, not the usual way.
- The waiting lines say what to do. The one waiting sees "The party goes down only when everyone is here"; the
  others see "Go there and press E: the party goes down together" (with their own Use key). Walking off the
  stairs says the party will not go without you.
- Players see each other on the map. Each player has a colour (the host yellow, then cyan, pink, orange, lime,
  violet, teal, tan), the same in every game. On the small map in the corner a player near by is a square, and
  one further off is an arrow on the map's edge pointing their way. On the whole map (the map key) each is a
  square with their name. A knocked-down player flashes red and is named "(down)"; an out player is a grey square
  where they fell. Players show even in parts of the level you have not seen (the map itself fills in only where
  you have been). Each game does this for itself: only that game needs 0.5.1.
- Quick messages: press T, then a number from 1 to 9, to say Thanks, Over here, Help, Wait, Let's go, Yes, No,
  Sorry or Take this. Everyone else sees who said it and where they are ("Ben: Over here! (to your left, 5
  tiles)"), the words over that player's head for a few seconds, and hears a sound. It works while knocked down.
  While the list is open the number keys don't use the hotbar. Only the number is sent, so each game shows its
  own words and nothing anyone types is ever shown; the host checks each message and how often a player speaks
  (three at once, then one every two seconds) before passing it on, and every game checks again. If T is one of
  your key bindings the next free letter is used. "Your player" in the Multiplayer window has a tick box to
  switch them off. Everyone who is to see them needs 0.5.1, the host too (an older game takes no notice).
- Escape works again while others are connected. The game looks at whether Escape is held, every tick, to open
  the pause menu or close the menu on top; since no menu stops the world while others are connected, that
  check also ran under the pause menu it had just opened and closed it in the next frame, so Escape seemed to do
  nothing, and a held Escape closed the level-up choice. Now, while Escape is held over a menu, the menu stops
  the game's own tick as it does alone and the mod runs the world's turn itself, so nothing stops for the others.
  Each game needs 0.5.1 for its own Escape.
- In the Multiplayer window, Escape goes back a page, and closes the window from its main page or the waiting
  room. It never leaves a room or a run. Before, it closed the whole window from any page.
- Fixed: a joiner's game could fail to take a level whose stairs it listed for the log (two loops over the
  level's things, one inside the other).
- Joiners hear the host's monsters: alerted, swinging, calling out and fleeing (the host's game tells the
  joiners, Link.MIRROR_VOICES), and walking for those that have a walking sound. Before, a joiner heard a
  monster only when their own hit made it cry out. Both games need 0.5.1.
- Joiners hear the level's music and ambient sound. The joiner's game never started them when it took the
  host's level. The joiner needs 0.5.1.
- The tests now press Use the way a player's key does (through the game's own keyDown, after the mod's frame),
  so they would have caught this. `nohold` turns the wait off, to see the old fault.
- For testers: `tools/test-escape.sh` (Escape everywhere, a pair against a game alone; `--old` shows the fault);
  MenuTest's `esc`, `key NAME`, `look`, `options`, `levelup`; CoopTest's `padstairs=`, `sneak=`, `stepaway=` and
  the old faults by `noopeners`, `nogate`, `nopadhold`; `MapMarksTest` (`mapat=`, `mapshots=`, `mapsay=`,
  `mapgo=`); `QuickTest` (`say=`, `sayburst=`, `sayhold=`, `sayflood=`, `saybad=`, `barkey=`, `quick=`,
  `sayshots=`).

## 0.5.0 (2026-12-14)

A mod check: everyone in a run needs the same mods that change the game. Everyone needs this version: a game on
0.4 and a game on 0.5 refuse each other (protocol 6).

- A mod "changes the game" if it has code, or data the game plays by: items, monsters, entities, the game's
  own settings, the HUD, dungeons, levels, generator themes and chunks. A mod with only pictures, textures,
  sounds, music, shaders, fonts or words is only for the player who has it and is never checked. Delver HD
  and this mod are never checked.
- Joining, a player whose mods that change the game are not the host's (one missing, one the host does not
  use, or another version of one) is refused, and told which. A player who was in the run is held to the
  same rule when coming back. A guest in a waiting room tells the host whenever their mods change, the host
  checks everyone again at Start, and each guest's game checks its own once more as the run starts.
- The refused player's Multiplayer window opens on **The host's mods**: each of the host's mods against
  theirs, with what to do: **Open page** for a Workshop item they lack or have another version of (its
  Workshop page in Steam, where they subscribe if they want it: the game never subscribes for them, since
  another game's list could name any item), **Switch on** for one they have switched off, **Switch off**
  for one the host does not use, and "ask the host" for one that is not on the Workshop. The page says
  that Workshop mods can run code. Mods are never sent from one game to another.
- **Mods** (on the Multiplayer page and in the waiting room) lists every mod you have: those that change
  the game with a tick box each, and those only for you. A switch is saved the game's own way
  (`save\modslist.dat`, as the game's Mods menu does). Switching is done on the main menu, outside a
  session, or in your waiting room while nobody is in it.
- A code mod switched on or off, a data mod switched on that has data the game reads only at start (its
  own settings, tiles, pictures' or words' definitions), and a data mod switched off that has its own
  settings, tiles or excluded files, take effect only when Delver starts again: until then the game neither
  hosts nor joins, and says so. A mod that changed, went or arrived on disk since Delver started counts the
  same way. Any other data mod switched counts from the next run. More than 64 mods that change the game:
  no hosting or joining.
- Over Steam, the friends list and the public list mark a run that needs other mods, with a **Mods** button
  to see which, before joining.
- The co-op run remembers the mods it was played with (`save\20\delvermp\mods.txt`). Continuing it with
  other mods shows "This run was played with other mods" in the waiting room, with what changed; it is
  allowed.
- For testers: `tools/stand-in-mods.sh` makes small stand-in mods in the test copy; `modsoff=A+B`,
  `modsoffat=T:A+B`, `modsgone=A+B`, `modsgarbage`, `modsquiet` and `protocol=N` are new test options.
- The log's "mods in use" line names mod folders, not their full paths.
- The Workshop page, the players' README and three of the page's pictures (the Multiplayer window, the
  waiting room and the pause menu's page, which now have a Mods button) are up to date.

## 0.4.0 (2026-12-13)

Up to eight players in a run, as many as the host chooses (four until it chooses). Everyone needs this version: a game on 0.3.x and a game on 0.4 refuse each other
(protocol 5).

- One host and up to seven players who join. The host chooses how many players the run takes, from two to
  eight: "Fewer" and "More" on the waiting room's page, and on the Multiplayer page of the pause menu while
  hosting the run; never fewer than are already in. The choice is kept for the next session
  (`players` in `multiplayer-settings.txt`, four until changed). Every game in the room shows the host's
  number ("3 of 5 players") and how many places are free. Every player sees every other: figure, name tag, attacks,
  knock-downs and what they have in flight. One player leaving changes nothing for the rest; the host leaving
  still ends the session for all.
- The waiting room has a row for each player, with Ready for each and a Remove button for each on the host's
  page. Start needs everyone ready and brings everyone into the run together. The room and the run are full
  at the host's number: a player beyond it is told "The party is full", and the Steam lobby is marked full.
- Monsters go for the nearest player they could notice who is standing. Their hits, knockback, pushes and
  status effects reach the right player's game, and so does a teleport trap.
- Every joiner sees and fights the host's monsters. A kill and its experience go to the player who hurt the
  monster last.
- Monsters are tougher the more of you there are: their health is multiplied by 1 + 0.5 for each player
  beyond the first (x1.5 for two, x2.5 for four, x4.5 for eight), counting everyone in the run when the
  monster first appears. They hit as hard as before and there are as many as before; bosses too. A monster
  keeps its toughness when someone joins or leaves. It is worth its experience times the same number to
  whoever kills it. The numbers are a first guess, to be tuned after play. Single player is unchanged. A
  co-op run saved before this gives its monsters their toughness once, when each level is next played with
  someone else in the run. A host playing alone meets monsters as in single player.
- The waiting room's line "The saved co-op run, below the camp" no longer runs past the window's edges; a
  long figure name and a cut-off player name no longer touch what is beside them.
- For testers: `toughlog` logs each monster as the host makes it tougher, and every monster of each level it
  enters with whether it had its toughness before (a level come back to, a save loaded again).
- Doors, buttons, pressure plates, spikes and breakables work for every player, and the level's sounds and
  lights reach every joiner.
- Loot is first come among all players, decided by the host. Gold is split evenly among the players in the
  level who are not out; the one who picked it up keeps what is left over. (Before, a joiner who was out
  still got half of what the host found.)
- Stairs, warps and the way out wait for every player who is not out, and the waiting line names who the
  party is waiting for. A player still loading the level holds the stairs shut.
- Any standing player can revive a knocked-down one. One reviver counts at a time, the first to start; a
  second is told someone already is. The run ends when nobody is left standing.
- An out player's view follows the nearest standing player, and they come back beside the party on the next
  floor.
- An item given to a player who left before their game had it goes back on the floor.
- The menu's page shrinks to fit when it is taller than the window.
- For testers: `tools/run-party.sh` starts a host and up to seven joiners, each its own player with an
  invented name (Ava, Ben, Cy, Dee, Eve, Fay, Gus, Hal) and a window of its own. `party=N` sets the host's
  party size for a test game; CoopTest's "wait for N other players" option is now `others=N`. With `arena`,
  each joiner stands on a tile of its own; `spot=` works in the wilderness a first run begins in. The test
  line every two seconds says the frame rate. `plaza` stands the host at the edge of an open floor in a
  dungeon level, so joiners given `spot=` stand in view of it: a picture of the whole party.
- The Workshop page, the players' README and the page's pictures describe up to eight players: the waiting
  room with eight, eight players together on the first floor, and the pause menu's page while hosting eight.

Tested with two, three and four games on one PC, by address; the party size with up to eight games: the
control in the host's and a guest's room, sizes two and three refusing the next player in the room and in the
run, six and eight games through the room into the camp (each seeing every other, at 60 frames a second).
Nothing over Steam was run with more than one joiner: the lobby's "full" mark, who the host lets connect and
invites with several players are changed by reading the code only. Tougher monsters were tested with one,
two and four games on one PC: x1, x1.5 and x2.5; a host's kill and a joiner's kill each paid the larger
experience once; a level come back to, the run continued after closing, and a run saved by the build before,
each with no monster made tougher twice; the stairs, revive, fight and loot tests again. Not played by people.

## 0.3.5 (2026-12-13)

- Menus no longer stop the world for both players. The host's pause menu (or map, level-up, options) froze the
  monsters, doors and traps for the joiner too; now, while you play together, neither game stops for a menu.
  A player with a menu open stands still and can be hurt, as in any game played together. Alone, menus stop
  the game as before.
- What the host's world does to the joiner now happens in the joiner's game: a monster's knockback, the push
  of an explosion, a status effect an explosion puts on them (slowed, poisoned, ...), and a teleport trap,
  which now reacts to the joiner and sends them where the game sends whoever stands on it.
- The joiner sees the host's monsters burning (with the game's flame on them), poisoned, paralysed, slowed or
  invisible.
- The joiner hears and sees what the host's level does: a button's or trigger's sound and message, a mover's
  start, running and stop sounds, a trap's click, and the level's linked lights and particle emitters
  switching, whatever switched them (a button, a trigger, a door, a breakable or a mover).
- A waiting room. Hosting from the Multiplayer window now opens a room before any game starts: both players
  see who is in it and how each looks, the joiner ticks Ready, and the host starts the run for both games at
  once. The host can invite an online Steam friend from the room, remove the player in it, or close it. F9
  still hosts at once, and a run being played still takes a joiner at any time.
- Public games. The host ticks **Public** in the waiting room (remembered for next time), and anyone on Steam
  can find the run under **Find a public game** on the Multiplayer window and join it, friend or not. The
  list shows waiting rooms first, then runs being played; a full run, or one on another version, is listed
  without a Join button. Strangers see the host's Steam name. Left unticked, only friends can join, as before.
- Safer with people you don't know well. What the other game sends (levels, items, monsters, characters) is
  loaded only as the kinds of things a level, an item or a character holds: the other game can no longer make
  yours build anything else. A message that can't be read is dropped on its own, where before one could make
  the mod give up on the whole session. A stranger who enters a host's Steam lobby no longer takes the second
  place in it.
- Still protocol 4: plays with 0.3.0 to 0.3.4 (a partner on 0.3.4 or before shows and hears none of the new
  things, and its player is not pushed, afflicted or teleported by the host's world; it cannot enter a
  waiting room, and is told to update or to join once the run has started).

## 0.3.4 (2026-12-13)

- Both players see what flies: monsters' arrows and spells, each other's arrows, spells and thrown items,
  lit bombs and thrown potions, and the explosions they end in. What they hit is worked out as before, in
  the game they were shot, cast or thrown in; the other game's copy is only there to be seen, and its burst
  or blast hurts nobody.
- The joiner's arrows that miss are no longer lost: where one lands it goes into the host's level, for either
  player to pick up.
- In the joiner's game, one of the host's potions caught in a blast no longer goes off again and again (each
  time hurting the monsters beside it); it stays whole, as it does in the host's game.
- The way out of the dungeon waits for the whole party, like stairs, and the orb counts in either player's
  pack. Without it, the game's own "cannot leave without the orb" shows, instead of the party being told it
  goes. With it, both go out to the game's ending together, and each finishes the game there.
- When either player picks up the orb, the escape begins in both games: the harder monsters, the music and
  the level changes the game makes for it.
- Still protocol 4: plays with 0.3.0 to 0.3.3. A partner on one of those shows nothing in flight, as before,
  and their orb isn't seen: only the host's own counts for the way out.

## 0.3.3 (2026-12-13)

- A Multiplayer menu. The main menu and the pause menu each have a Multiplayer button that opens a window
  made of the game's own menu parts: host or continue the co-op run, host a new one, join a Steam friend
  picked from a list of those hosting right now, or a typed address (remembered), end the session or leave, and a "Your player" page with your name, your
  figure (with its picture) and the name-tag switch. A line there and at the foot of the main menu says
  where multiplayer stands, so a join from the main menu is no longer silent. The keys still work.
- Each player chooses how their partner sees them: F7, on the main menu or in a game, goes through nine of
  the game's own monsters (the thief, the second thief, the druid, the druidette, the mage, the zombie, the
  goblin, the goblin warrior and the skeleton) and says which on screen. A partner already joined sees the
  change at once, from the front and from behind.
- The other player's name is shown over their head, in the game's own in-world text, turned to face you.
- A new file beside the game, `multiplayer-settings.txt`, keeps the choice (`figure`) and whether names are
  shown (`nametags=off` hides them). The menu sets both, and a name for a player Steam does not name.
- Still protocol 4: plays with 0.3.0 to 0.3.2. A partner on one of those is drawn as the thief, and sees you
  as the thief.

## 0.3.2 (2026-12-12)

- The other player shows their back when they look away from you, and their front when they look your way.
- The portal in the dark place a new game begins in now takes the party through when both players stand
  in it. (Its glow sets off an exit that stands two tiles away, and only a player right at that exit
  counted as being at it, so the party was stuck there.)
- F8 (invite every online Steam friend) is gone. The host invites from Steam's own overlay instead: F9 to
  host, then Shift+Tab and the friends list.
- A new co-op run always begins at the camp, never in the game's tutorial. A run already saved in the
  tutorial goes on where it is; Shift+F9 starts a new one.
- Still protocol 4: plays with 0.3.0 and 0.3.1.

## 0.3.1 (2026-12-12)

- Better monster backs: the mod now ships a back view of every monster, all of its animation frames, made
  ahead of time from the game's own sprites (the worm, drawn side-on, is its front turned around). They
  are used when the monster art loaded is exactly the game's own; with a texture mod the back views are
  still worked out from that mod's art when it loads, as in 0.3.0.
- Still protocol 4: plays with 0.3.0, each game showing its own backs.

## 0.3.0 (2026-12-12)

- The other player is animated with the game's own frames: walking, winding up, attacking, and lying on the
  floor when knocked down.
- Monsters show their backs: a monster facing away from you (going for your partner, or walking off) is drawn
  from behind. The back views are made when the game loads its art, from whatever monster art is loaded;
  none ships with the mod. They are worked out by a program and some are rough.
- Protocol 4: both players need this version.

## 0.2.0 (2026-12-12)

- Experience and kills are each player's own: they go to the player who hurt the monster last. Burning,
  poison and traps count for whoever hurt it last.
- Revive after Gunfire Reborn's: knocked down with 16 seconds to be revived (2 less each further time in a
  run, never under 4), crawling while down, the countdown stopped while a revive is in progress.
- Out of time, a player watches the other and comes back beside them on the next floor; the stairs don't
  wait for a player who is out. The run ends when nobody is left standing.
- Protocol 3: both players need this version.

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
