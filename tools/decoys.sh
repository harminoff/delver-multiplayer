#!/bin/sh
# decoys.sh make|record|check
#
# Decoy single-player saves in the test copy, to show that co-op never touches slots 0 to 2.
#   make     play a new game in slot 0 for a few seconds and leave it for the menu (the game saves it), then
#            copy it to slots 1 and 2 (with game_0.dat to game_1.dat and game_2.dat). Wipes the copy's
#            saves first. No other test game may be running.
#   record   write a checksum of every file under save/0, save/1 and save/2 and of game_0.dat to game_2.dat
#            to test/decoys.sha
#   check    compare them now with test/decoys.sha: "decoys: unchanged" or the differences
here="$(cd "$(dirname "$0")" && pwd)"
test="$here/../test"
save="$test/game/save"
sums() {
    ( cd "$save" && find 0 1 2 game_0.dat game_1.dat game_2.dat -type f 2>/dev/null | sort | xargs -r sha256sum )
}
case "$1" in
    make)
        find "$save" -mindepth 1 -maxdepth 1 ! -name options.txt -exec rm -rf {} +
        "$here/run-test.sh" decoy "slot=0,small,tough,save=16,quit=20"
        if [ ! -f "$save/0/player.dat" ]; then echo "decoys: slot 0 was not saved"; exit 1; fi
        cp -r "$save/0" "$save/1"
        cp -r "$save/0" "$save/2"
        cp "$save/game_0.dat" "$save/game_1.dat"
        cp "$save/game_0.dat" "$save/game_2.dat"
        echo "decoys: made"
        sums
        ;;
    record)
        sums > "$test/decoys.sha"
        echo "decoys: recorded $(wc -l < "$test/decoys.sha") files"
        ;;
    check)
        sums > "$test/decoys.now"
        if [ ! -s "$test/decoys.now" ]; then echo "decoys: NONE FOUND"; exit 1; fi
        if diff "$test/decoys.sha" "$test/decoys.now"; then
            echo "decoys: unchanged ($(wc -l < "$test/decoys.now") files)"
        else
            echo "decoys: CHANGED"
            exit 1
        fi
        ;;
    *) echo "decoys.sh make|record|check"; exit 2 ;;
esac
