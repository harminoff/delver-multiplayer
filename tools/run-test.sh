#!/bin/sh
# run-test.sh <name> "<DELVERMP_TEST options>": starts one game from the test copy in test/game,
# with its output in test/<name>.log. See "Testing without two people" in the README.
cd "$(dirname "$0")/../test/game" || exit 1
DELVERMP_TEST="$2" ./jre-x64-windows/bin/java.exe -Xmx884m -jar delver.jar > "../$1.log" 2>&1
