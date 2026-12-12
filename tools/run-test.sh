#!/bin/sh
# run-test.sh <name> "<DELVERMP_TEST options>" [port]: starts one game from the test copy in test/game,
# with its output in test/<name>.log, and waits for it to close. The game's Windows process id is in
# test/<name>.pid while it runs (run-pair.sh's --kill-join uses it). DELVERMP_ID_FILE, if set, names the
# identity file the game uses (see Identity.java). See "Testing without two people" in the README.
cd "$(dirname "$0")/../test/game" || exit 1
if [ -n "$3" ]; then export DELVERMP_PORT="$3"; fi
DELVERMP_TEST="$2" ./jre-x64-windows/bin/java.exe -Xmx884m -jar delver.jar > "../$1.log" 2>&1 &
pid=$!
cat "/proc/$pid/winpid" > "../$1.pid" 2>/dev/null
wait $pid
rm -f "../$1.pid"
