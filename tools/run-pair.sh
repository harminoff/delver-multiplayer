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
#
# Without --fresh or --fresh-coop nothing is wiped, so a run continues what the last one saved.
here="$(cd "$(dirname "$0")" && pwd)"
test="$here/../test"
joinid=join
rejoinid=
kill=
rejoin=
rejoinopts=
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
        *) break ;;
    esac
done
[ -z "$rejoinid" ] && rejoinid="$joinid"
rm -f "$test/host.log" "$test/join.log" "$test/join2.log"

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

"$here/run-test.sh" host "host,small,at=20:40,$1" "$3" &
sleep 8
(
    DELVERMP_ID_FILE="multiplayer-id-$joinid.txt" "$here/run-test.sh" join "join,small,at=680:40,$2" "$3" &
    joiner=$!
    if [ -n "$kill" ]; then
        sleep "$kill"
        kill_game join
    fi
    wait $joiner
    if [ -n "$rejoin" ]; then
        sleep "$rejoin"
        DELVERMP_ID_FILE="multiplayer-id-$rejoinid.txt" "$here/run-test.sh" join2 "join,small,at=680:420,$rejoinopts" "$3"
    fi
) &
wait
