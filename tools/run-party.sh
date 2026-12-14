#!/bin/bash
# run-party.sh [options] "<host options>" "<join 1 options>" ["<join 2 options>" ...] [port]
#
# Starts a hosting game and, eight seconds later, one joining game for each option string after the host's,
# a few seconds apart, all from test/game, and waits for every one to close. Give each a quit=N option or they
# never do. A last argument that is a number is the port (DELVERMP_PORT; ports of their own let several parties
# run at once). "host" and "join" are added to the options for you (they press F9 and F10 from the menu), and
# so are "small" and a place on screen. Up to seven joiners each have a place of their own on a 1920 by 1080
# screen or larger (host and joiners in three rows); an eighth or later shares one. Each game is given an
# invented name unless its options name one (name=...): the host Ava, the joiners Ben, Cy, Dee, Eve, Fay, Gus,
# Hal, Ivy, in order. (The name is kept in that game's identity file, as the menu's Name field keeps it.)
#
# Each joiner is a player of its own: joiner K uses the identity file multiplayer-id-joinK.txt (joiner 1:
# multiplayer-id-join.txt, the same one run-pair.sh's joiner uses) and so the settings file
# multiplayer-settings-joinK.txt. Output: test/host.log, test/join.log, test/join2.log, test/join3.log, ...
#
#   --fresh          wipe all of the test copy's saves first, so every game starts a new one at the camp
#   --fresh-coop     wipe only the co-op saves (save/20 to save/29, their game_N.dat, save/coop-old-*)
#   --gap S          seconds between one joiner starting and the next (default 4; 0 starts them together)
#   --kill K:T       kill joiner K's process T seconds after it starts (not a clean leave)
#   --again K:T "<options>"   T seconds after joiner K has gone (quit, stop or killed), start it again, with the
#                    same identity and these options; its output is test/joinK-again.log
#   --standin        every game talks over the test stand-in for Steam P2P instead of a socket ("standin" is
#                    added to the options, and "peer=joinK" to joiner K's)
#
# Without --fresh or --fresh-coop nothing is wiped, so a party continues what the last one saved. Never runs
# Steam (there is no --steam here). Example, three players at the camp, the third standing apart and walking:
#
#   tools/run-party.sh --fresh-coop "quit=70" "spot=2:0,quit=60" "spot=-2:1,pace=2,quit=55" 48020
here="$(cd "$(dirname "$0")" && pwd)"
test="$here/../test"
gap=4
standin=
kills=()
agains=()
againopts=()
while [ $# -gt 0 ]; do
    case "$1" in
        --fresh)
            find "$test/game/save" -mindepth 1 -maxdepth 1 ! -name options.txt -exec rm -rf {} +
            shift ;;
        --fresh-coop)
            rm -rf "$test/game/save"/2[0-9] "$test/game/save"/game_2[0-9].dat "$test/game/save"/coop-old-*
            rm -f "$test/game/delvermp-test-marks.txt"
            shift ;;
        --gap) gap="$2"; shift 2 ;;
        --kill) kills+=("$2"); shift 2 ;;
        --again) agains+=("$2"); againopts+=("$3"); shift 3 ;;
        --standin) standin="standin,"; shift ;;
        *) break ;;
    esac
done
[ $# -ge 2 ] || { echo "run-party: give the host's options and at least one joiner's"; exit 1; }
hostopts="$1"
shift
port=
args=("$@")
last="${args[${#args[@]}-1]}"
if [[ "$last" =~ ^[0-9]+$ ]]; then
    port="$last"
    unset 'args[${#args[@]}-1]'
fi
count=${#args[@]}

# Joiner K's name for its log and process id file, and its identity file.
name_of() { if [ "$1" -eq 1 ]; then echo join; else echo "join$1"; fi; }
places=("680:40" "1340:40" "20:420" "680:420" "1340:420" "20:800" "680:800" "1340:800")
names=(Ben Cy Dee Eve Fay Gus Hal Ivy)
# The options with an invented name added, unless they name one already.
named() { case ",$1," in *,name=*) echo "$1" ;; *) echo "name=$2,$1" ;; esac; }

# Every joiner log from before, so none from a larger party is mistaken for this one's.
rm -f "$test/host.log" "$test"/join.log "$test"/join[0-9]*.log "$test"/join-again.log

# Kills a test game by the process id run-test.sh wrote, only if it is the test copy's own java.exe.
kill_game() {
    winpid="$(cat "$test/$1.pid" 2>/dev/null)"
    [ -z "$winpid" ] && { echo "run-party: no process id for $1"; return; }
    where="$(powershell -NoProfile -Command "(Get-Process -Id $winpid -ErrorAction SilentlyContinue).Path")"
    case "$where" in
        *test\\game\\jre-x64-windows\\bin\\java.exe*)
            taskkill //F //PID "$winpid" > /dev/null && echo "run-party: killed $1 (process $winpid)" ;;
        *) echo "run-party: not killing process $winpid ($where)" ;;
    esac
}

"$here/run-test.sh" host "host,small,at=20:40,$standin$(named "$hostopts" Ava)" "$port" &
sleep 8
for k in $(seq 1 "$count"); do
    name="$(name_of "$k")"
    opts="$(named "${args[$((k-1))]}" "${names[$(((k-1) % ${#names[@]}))]}")"
    place="${places[$(((k-1) % ${#places[@]}))]}"
    peer=
    [ -n "$standin" ] && peer="peer=$name,"
    kill=
    for one in "${kills[@]}"; do [ "${one%%:*}" = "$k" ] && kill="${one#*:}"; done
    again=
    againo=
    for i in "${!agains[@]}"; do
        if [ "${agains[$i]%%:*}" = "$k" ]; then again="${agains[$i]#*:}"; againo="${againopts[$i]}"; fi
    done
    (
        DELVERMP_ID_FILE="multiplayer-id-$name.txt" "$here/run-test.sh" "$name" "join,small,at=$place,$standin$peer$opts" "$port" &
        joiner=$!
        if [ -n "$kill" ]; then
            sleep "$kill"
            kill_game "$name"
        fi
        wait $joiner
        if [ -n "$again" ]; then
            sleep "$again"
            echo "run-party: starting $name again"
            DELVERMP_ID_FILE="multiplayer-id-$name.txt" "$here/run-test.sh" "$name-again" "join,small,at=$place,$standin$peer$(named "$againo" "${names[$(((k-1) % ${#names[@]}))]}")" "$port"
        fi
    ) &
    [ "$k" -lt "$count" ] && [ "$gap" != "0" ] && sleep "$gap"
done
wait
