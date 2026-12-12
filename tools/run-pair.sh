#!/bin/sh
# run-pair.sh [--fresh] "<host options>" "<join options>" [port]
#
# Starts a hosting game and, eight seconds later, a joining one, both from test/game, and waits for both
# to close. Give each a quit=N option or they never do. Their output goes to test/host.log and
# test/join.log. --fresh wipes the test copy's saves first, so both start a new game at the camp.
# "host" and "join" are added to the options for you; "small" and a place on screen are too.
here="$(cd "$(dirname "$0")" && pwd)"
if [ "$1" = "--fresh" ]; then
    shift
    find "$here/../test/game/save" -mindepth 1 -maxdepth 1 ! -name options.txt -exec rm -rf {} +
fi
rm -f "$here/../test/host.log" "$here/../test/join.log"
"$here/run-test.sh" host "slot=0,host,small,at=20:40,$1" "$3" &
sleep 8
"$here/run-test.sh" join "slot=1,join,small,at=680:40,$2" "$3" &
wait
