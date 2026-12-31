#!/bin/sh
# run-test.sh <name> "<DELVERMP_TEST options>" [port]: starts one game from the test copy in test/game,
# with its output in test/<name>.log, and waits for it to close. The game's Windows process id is in
# test/<name>.pid while it runs (run-pair.sh's --kill-join uses it). DELVERMP_ID_FILE, if set, names the
# identity file the game uses (see Identity.java). See "Testing without two people" in docs/HOW-IT-WORKS.md.
#
# Each game gets a temp folder of its own (test/tmp-<name>): with Steam on, two games sharing one would
# collide on the Steam library steamworks4j unpacks there. The mod's own log file is
# test/game/multiplayer-log-<name>.txt.
#
# DELVERMP_HOST_JAVA, if set, holds more options for Java, for the game named "host" only: a recording of what it spends
# its time on, for example -XX:StartFlightRecording=settings=profile,filename=../host.jfr,dumponexit=true
# (read it with a newer Java's jfr tool).
cd "$(dirname "$0")/../test/game" || exit 1
if [ -n "$3" ]; then export DELVERMP_PORT="$3"; fi
mkdir -p "../tmp-$1"
java=
[ "$1" = host ] && java="$DELVERMP_HOST_JAVA"
DELVERMP_LOG="multiplayer-log-$1.txt" DELVERMP_TEST="$2" ./jre-x64-windows/bin/java.exe -Xmx884m $java "-Djava.io.tmpdir=../tmp-$1" -jar delver.jar > "../$1.log" 2>&1 &
pid=$!
cat "/proc/$pid/winpid" > "../$1.pid" 2>/dev/null
wait $pid
rm -f "../$1.pid"
