#!/bin/sh
# stand-in-mods.sh make|remove|list
#
# Small stand-in mods in the test copy (test/game/mods), for testing the mod check without any real mod. Every
# file is made here and holds only a line of made-up text: no game data, no game art. The game reads none of
# them (it reads data/items.dat and the like, never these names), so they change nothing in play; the mod check
# still counts the ones with a file under data/ as mods that change the game.
#
#   StandInArt           a text file under textures/ and levels/standin-splash.bin (a title-screen scene): a mod
#                        only for the player who has it (not counted)
#   StandInRules         data/standin-rules.dat, no modInfo.json: a counted mod that is not on the Workshop
#                        (known as local:StandInRules)
#   StandInExtra         data/standin-extra.dat: another counted local mod
#   StandInWorkshop      modInfo.json saying Workshop item 1000000001 ("Stand-in Workshop Rules", a made-up id),
#                        and data/standin-workshop.dat, version 1
#   StandInWorkshopNew   the same Workshop id and title, with version 2 of that file: "another version"
#   StandInCode          only java/main.txt, holding a comment line and no class to start: counted as a code
#                        mod (switching it on or off waits for a restart of Delver), and the loader starts nothing;
#                        java/src/StandIn.java beside it is not counted
#
# Both test games run from the same folder, so each says which of these it does not have with the test options
# modsoff=NAME+NAME (switched off in that game's memory only) and modsgone=NAME+NAME (as if not there at all).
#   make    writes them (again)
#   remove  takes them away, and their lines in the copy's save/modslist.dat with them
#   list    shows what is there
here="$(cd "$(dirname "$0")" && pwd)"
mods="$here/../test/game/mods"
names="StandInArt StandInRules StandInExtra StandInWorkshop StandInWorkshopNew StandInCode"
case "$1" in
    make)
        [ -d "$mods" ] || { echo "stand-in-mods: no test copy at $mods (run make-test-copy.ps1)"; exit 1; }
        for name in $names; do rm -rf "$mods/$name"; done
        mkdir -p "$mods/StandInArt/textures" "$mods/StandInRules/data" "$mods/StandInExtra/data" "$mods/StandInWorkshop/data" "$mods/StandInWorkshopNew/data" "$mods/StandInCode/java"
        printf '# A stand-in code mod for the mod check test: no class to start.\n' > "$mods/StandInCode/java/main.txt"
        # Not counted: an author's sources beside the code, and a scene behind the title screen.
        mkdir -p "$mods/StandInCode/java/src" "$mods/StandInArt/levels"
        printf '// a stand-in source file: not used by the loader\n' > "$mods/StandInCode/java/src/StandIn.java"
        printf 'a stand-in scene\n' > "$mods/StandInArt/levels/standin-splash.bin"
        printf 'A stand-in mod for the mod check test: only for the player who has it.\n' > "$mods/StandInArt/textures/standin-note.txt"
        printf '{ "standin": "rules", "version": 1 }\n' > "$mods/StandInRules/data/standin-rules.dat"
        printf '{ "standin": "extra", "version": 1 }\n' > "$mods/StandInExtra/data/standin-extra.dat"
        printf '{workshopId:1000000001,title:Stand-in Workshop Rules}\n' > "$mods/StandInWorkshop/modInfo.json"
        printf '{ "standin": "workshop", "version": 1 }\n' > "$mods/StandInWorkshop/data/standin-workshop.dat"
        printf '{workshopId:1000000001,title:Stand-in Workshop Rules}\n' > "$mods/StandInWorkshopNew/modInfo.json"
        printf '{ "standin": "workshop", "version": 2 }\n' > "$mods/StandInWorkshopNew/data/standin-workshop.dat"
        echo "stand-in-mods: made $names"
        ;;
    remove)
        for name in $names; do rm -rf "$mods/$name"; done
        list="$here/../test/game/save/modslist.dat"
        if [ -f "$list" ] && grep -q "StandIn" "$list"; then
            # The game writes the list as JSON: each switch "folder": true|false. The others are written back as they were.
            kept="$(grep -o '"[^"]*" *: *\(true\|false\)' "$list" | grep -v 'StandIn' | grep -v '"modsEnabled"')"
            if [ -z "$kept" ]; then
                rm -f "$list"
                echo "stand-in-mods: save/modslist.dat held only theirs: removed"
            else
                { printf '{\n"modsEnabled": {\n'; printf '%s\n' "$kept" | sed -e 's/^/    /' -e '$!s/$/,/'; printf '}\n}\n'; } > "$list"
                echo "stand-in-mods: their lines taken out of save/modslist.dat"
            fi
        fi
        echo "stand-in-mods: removed"
        ;;
    list)
        for name in $names; do [ -d "$mods/$name" ] && echo "$name: $(find "$mods/$name" -type f | sed "s|$mods/$name/||" | tr '\n' ' ')"; done
        [ -f "$here/../test/game/save/modslist.dat" ] && { echo "save/modslist.dat:"; cat "$here/../test/game/save/modslist.dat"; }
        ;;
    *) echo "stand-in-mods.sh make|remove|list"; exit 2 ;;
esac
