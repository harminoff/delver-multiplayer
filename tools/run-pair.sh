#!/bin/sh
# run-pair.sh [options] "<host options>" "<join options>" [port]
#
# Starts a hosting game and, eight seconds later, a joining one, both from test/game, and waits for both
# to close. Give each a quit=N option or they never do. Their output goes to test/host.log and
# test/join.log. "host" and "join" are added to the options for you (they press F9 and F10 from the
# menu); "small" and a place on screen are too. The joiner uses its own identity file
# (multiplayer-id-join.txt), so the two games on one PC are two players.
#
#   --fresh          wipe all of the test copy's saves first, so both start a new game at the camp
#   --fresh-coop     wipe only the co-op saves (save/20, save/21, their game_N.dat, save/coop-old-*): a new
#                    co-op run, with whatever is in slots 0 to 2 (decoys) left alone
#   --join-id NAME   the joiner is another player: identity file multiplayer-id-NAME.txt
#   --kill-join N    kill the joiner's process N seconds after it starts (not a clean leave)
#   --rejoin N "<join options>"   N seconds after the first joiner has gone, start another joiner (with the
#                    same identity unless --rejoin-id is given) with these options; its output is test/join2.log
#   --rejoin-id NAME the second joiner's identity file is multiplayer-id-NAME.txt
#   --standin        both games (and a second joiner) talk over the test stand-in for Steam P2P instead of a
#                    socket ("standin" is added to their options; see StandInCarrier.java for its own)
#   --solo           start only the hosting game (the join options are ignored)
#   --steam          switch Steam on in the test copy for this run only: steam_appid.txt (249630) is written
#                    into test/game and removed when the games have closed, and first the copy's mod list
#                    (save/modslist.dat) is written with every Workshop folder switched off. Afterwards the
#                    games' output is checked: no Workshop mod in use, no code loaded from outside the copy's
#                    mods folder, no achievement. Uses the real Steam account: a Steam-on test must only stand
#                    still (the mod's test helper closes a game asked to do more).
#
# Without --fresh or --fresh-coop nothing is wiped, so a run continues what the last one saved.
here="$(cd "$(dirname "$0")" && pwd)"
test="$here/../test"
joinid=join
rejoinid=
kill=
rejoin=
rejoinopts=
standin=
solo=
steam=
while [ $# -gt 0 ]; do
    case "$1" in
        --fresh)
            find "$test/game/save" -mindepth 1 -maxdepth 1 ! -name options.txt -exec rm -rf {} +
            shift ;;
        --fresh-coop)
            rm -rf "$test/game/save/20" "$test/game/save/21" "$test/game/save/game_20.dat" "$test/game/save/game_21.dat" "$test/game/save"/coop-old-*
            rm -f "$test/game/delvermp-test-marks.txt"
            shift ;;
        --join-id) joinid="$2"; shift 2 ;;
        --kill-join) kill="$2"; shift 2 ;;
        --rejoin) rejoin="$2"; rejoinopts="$3"; shift 3 ;;
        --rejoin-id) rejoinid="$2"; shift 2 ;;
        --standin) standin="standin,"; shift ;;
        --solo) solo=1; shift ;;
        --steam) steam=1; shift ;;
        *) break ;;
    esac
done
[ -z "$rejoinid" ] && rejoinid="$joinid"
rm -f "$test/host.log" "$test/join.log" "$test/join2.log"

workshop="/c/Program Files (x86)/Steam/steamapps/workshop/content/249630"
if [ -n "$steam" ]; then
    # Every Workshop folder the game could be told of, off, in the form the game keys them by (and with
    # forward slashes too). A folder not named would be on, so the list is made from the folders themselves.
    [ -d "$workshop" ] || { echo "run-pair: no Workshop folder at $workshop; not starting Steam"; exit 1; }
    list="$test/game/save/modslist.dat"
    {
        printf '{\n"modsEnabled": {\n'
        first=1
        for dir in "$workshop"/*/; do
            id="$(basename "$dir")"
            [ -n "$first" ] || printf ',\n'
            first=
            printf '    "C:\\\\Program Files (x86)\\\\Steam\\\\steamapps\\\\workshop\\\\content\\\\249630\\\\%s": false,\n' "$id"
            printf '    "C:/Program Files (x86)/Steam/steamapps/workshop/content/249630/%s": false' "$id"
        done
        printf '\n}\n}\n'
    } > "$list"
    echo "run-pair: Steam on for this run; $(ls -d "$workshop"/*/ | wc -l) Workshop folder(s) switched off in save/modslist.dat"
    printf '249630' > "$test/game/steam_appid.txt"
    trap 'rm -f "$test/game/steam_appid.txt"' EXIT INT TERM
fi

# Kills a test game by the process id run-test.sh wrote, only if it is the test copy's own java.exe.
kill_game() {
    winpid="$(cat "$test/$1.pid" 2>/dev/null)"
    [ -z "$winpid" ] && { echo "run-pair: no process id for $1"; return; }
    where="$(powershell -NoProfile -Command "(Get-Process -Id $winpid -ErrorAction SilentlyContinue).Path")"
    case "$where" in
        *test\\game\\jre-x64-windows\\bin\\java.exe*)
            taskkill //F //PID "$winpid" > /dev/null && echo "run-pair: killed $1 (process $winpid)" ;;
        *) echo "run-pair: not killing process $winpid ($where)" ;;
    esac
}

"$here/run-test.sh" host "host,small,at=20:40,$standin$1" "$3" &
if [ -z "$solo" ]; then
    sleep 8
    (
        DELVERMP_ID_FILE="multiplayer-id-$joinid.txt" "$here/run-test.sh" join "join,small,at=680:40,$standin$2" "$3" &
        joiner=$!
        if [ -n "$kill" ]; then
            sleep "$kill"
            kill_game join
        fi
        wait $joiner
        if [ -n "$rejoin" ]; then
            sleep "$rejoin"
            DELVERMP_ID_FILE="multiplayer-id-$rejoinid.txt" "$here/run-test.sh" join2 "join,small,at=680:420,$standin$rejoinopts" "$3"
        fi
    ) &
fi
wait

if [ -n "$steam" ]; then
    rm -f "$test/game/steam_appid.txt"
    echo "run-pair: Steam off again (steam_appid.txt removed)"
    bad=
    for log in "$test/host.log" "$test/join.log" "$test/join2.log"; do
        [ -f "$log" ] || continue
        name="$(basename "$log")"
        grep -h "Found Workshop Mod" "$log" | sed "s/^/run-pair: $name: Steam told the game of /"
        if grep -h "mods in use:" "$log" | grep -qi "workshop"; then echo "run-pair: $name: A WORKSHOP MOD WAS IN USE"; bad=1; fi
        grep -h "mods in use:" "$log" | sed "s/^/run-pair: $name: /"
        if grep -h "Loaded code from" "$log" | grep -v 'test\\game\\mods\\DelverMultiplayer\\java' | grep -q .; then
            echo "run-pair: $name: CODE WAS LOADED FROM OUTSIDE THE TEST COPY'S MOD"; bad=1
        fi
        grep -h "Code mods are on" "$log" | sed "s/^/run-pair: $name: /"
        if grep -qi "achievement" "$log"; then echo "run-pair: $name: THE WORD ACHIEVEMENT IS IN THE LOG:"; grep -i "achievement" "$log"; bad=1; fi
    done
    if [ -f "$test/game/modloader-log.txt" ]; then
        if grep "Loaded code from" "$test/game/modloader-log.txt" | grep -v 'test\\game\\mods\\DelverMultiplayer\\java' | grep -q .; then
            echo "run-pair: modloader-log.txt: CODE WAS LOADED FROM OUTSIDE THE TEST COPY'S MOD"; bad=1
        fi
        sed "s/^/run-pair: modloader-log.txt: /" "$test/game/modloader-log.txt"
    fi
    [ -z "$bad" ] && echo "run-pair: no Workshop mod was in use, no outside code was loaded, no achievement was logged"
fi
