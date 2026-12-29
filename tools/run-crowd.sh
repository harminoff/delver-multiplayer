#!/bin/bash
# run-crowd.sh [--fresh-coop] [--attach] N "<host options>" ["<crowd options>"] [port]
#
# One real hosting game from test/game and N pretend players (tools/crowd/delvermp/Crowd.java, one small program), for
# seeing what a big party costs the host without a game open for each. It waits until the host closes: give the host
# quit=N, or play in it yourself and close it. The host is given "host,standin,party=N+1", a place on screen, "measure=10"
# (its "measure:" lines) and "small" unless its options have a size. The crowd's options are described at the top of
# Crowd.java. Output: test/host.log and test/crowd.log; the "crowd:" lines are shown here as they come.
#
#   --fresh-coop   wipe the co-op saves first (as run-party.sh does): new players are let in only at the camp
#   --attach       start no host: the pretend players join a test game already hosting with standin on that port
#
#   tools/run-crowd.sh --fresh-coop 15 "unhurt,maze=15:4:101:300,mazewalk=apart,quit=90" "walk=apart" 48100
#   tools/run-crowd.sh --fresh-coop 15 "unhurt,size=1280:720" "walk=together" 48100     # and play among them
#
# Only ever this PC, only the test copy, never Steam. Build the mod into the test copy first (tools/make-test-copy.ps1).
here="$(cd "$(dirname "$0")" && pwd)"
test="$here/../test"
attach=
while [ $# -gt 0 ]; do
    case "$1" in
        --fresh-coop)
            rm -rf "$test/game/save"/2[0-9] "$test/game/save"/game_2[0-9].dat "$test/game/save"/coop-old-*
            rm -f "$test/game/delvermp-test-marks.txt"
            shift ;;
        --attach) attach=1; shift ;;
        *) break ;;
    esac
done
[[ "$1" =~ ^[0-9]+$ ]] && [ "$1" -ge 1 ] && [ "$1" -le 254 ] || { echo "run-crowd: say how many pretend players (1 to 254)"; exit 1; }
n="$1"
hostopts="$2"
crowdopts="$3"
port="${4:-47800}"

# The program, against the mod as it is in the test copy, with what the mods there bring (a level may hold their things).
game="$test/game"
out="$test/crowd-classes"
classes="$game/delver.jar"
for java in "$game"/mods/*/java; do [ -d "$java" ] && classes="$classes;$java"; done
classes="$(cygpath -wp "$(echo "$classes" | sed 's/;/:/g')")"
mkdir -p "$out" "$test/crowd-run"
javac -Xlint:-options --release 8 -encoding UTF-8 -cp "$classes" -d "$(cygpath -w "$out")" "$(cygpath -w "$here/crowd/delvermp/Crowd.java")" || exit 1

if [ -z "$attach" ]; then
    size=small,
    case ",$hostopts," in *,size=*|*,small,*) size= ;; esac
    measure=measure=10,
    case ",$hostopts," in *,measure=*) measure= ;; esac
    named=name=Ava,
    case ",$hostopts," in *,name=*) named= ;; esac
    "$here/run-test.sh" host "host,standin,party=$((n + 1)),at=20:40,$size$measure$named$hostopts" "$port" &
fi
(
    cd "$test/crowd-run" || exit 1
    DELVERMP_PORT="$port" DELVERMP_TEST="players=$n,$crowdopts" ../game/jre-x64-windows/bin/java.exe -Xmx3g -Djava.io.tmpdir=. -cp "$(cygpath -w "$out");$classes" delvermp.Crowd 2>&1 \
        | tee ../crowd.log | grep --line-buffered "^crowd:"
)
wait
