#!/bin/sh
# test-escape.sh [--old] [port]
#
# The Escape key in a connected game, host and joiner, pressed as a player's keyboard does (MenuTest's "esc"
# step, TestKeys). A new co-op run (--fresh-coop) through the waiting room by menu, then in the run: the pause
# menu opened and closed, the inventory and the map closed, the Multiplayer window from the pause menu a page
# back and closed, a long press, the game's options, and the level-up choice (which Escape leaves open, as
# alone). Every "look" each game logs is compared with what a game alone shows, and the game's clock must go
# on under the pause menu. Says PASS or FAIL for each game; takes about two minutes.
#
#   --old   pass noescape to both games: what 0.5.1 and before did (the pause menu Escape opens closes again
#           at once). Both games should then FAIL.
#
# The pair writes the address it joined into test/game/multiplayer-settings-join.txt; reset it afterwards if
# that matters to the next test.
here="$(cd "$(dirname "$0")" && pwd)"
test="$here/../test"
old=
[ "$1" = "--old" ] && { old="noescape,"; shift; }
port="${1:-47820}"

# T:STEP lists, the times moved by an offset.
steps() {
    off=$1
    out=
    saved=$IFS; IFS='|'
    for s in $2; do
        t=${s%%:*}; w=${s#*:}
        out="$out${out:+"+"}$((t + off)):$w"
    done
    IFS=$saved
    printf '%s' "$out"
}
game="0:look|1:esc|3:look|5:look|6:esc|8:look|10:key INVENTORY|12:look|13:esc|15:look|17:key MAP|19:look|20:esc|22:look|24:esc|26:look|27:open|29:look|30:Your player|31:look|32:esc|34:look|35:esc|37:look|39:esc 60|42:look|44:esc|46:look|48:options|50:look|51:esc|53:look|55:levelup|57:look|58:esc|60:look|61:esc 60|64:look"
room_host="4:mainmenu|8:open|10:Host a co-op run|12:look|13:Your player|14:look|15:esc|16:look|17:esc|18:look|19:open|20:look|21:Mods|22:look|23:esc|24:look|38:Start the run"
room_join="4:mainmenu|7:open|8:address 127.0.0.1:$port|9:look|10:esc|11:look|12:open|13:address 127.0.0.1:$port|14:Join address|18:look|19:Your player|20:look|21:esc|22:look|23:esc|24:look|25:open|26:look|27:Ready"
host="${old}tough,menu=$(steps 0 "$room_host")+$(steps 55 "$game"),quit=125"
join="${old}tough,menu=$(steps 0 "$room_join")+$(steps 47 "$game"),quit=118"

"$here/run-pair.sh" --fresh-coop "$host" "$join" "$port" > /dev/null 2>&1

in_game='no menu; inventory shut
PauseOverlay; inventory shut
PauseOverlay; inventory shut
no menu; inventory shut
no menu; inventory open
no menu; inventory shut
MapOverlay; inventory shut
no menu; inventory shut
PauseOverlay; inventory shut
Window; the Multiplayer window shows "Multiplayer"; inventory shut
Window; the Multiplayer window shows "Your player"; inventory shut
Window; the Multiplayer window shows "Multiplayer"; inventory shut
no menu; inventory shut
PauseOverlay; inventory shut
no menu; inventory shut
OptionsOverlay; inventory shut
no menu; inventory shut
LevelUpOverlay; inventory shut
LevelUpOverlay; inventory shut
LevelUpOverlay; inventory shut'
want_host='Window; the Multiplayer window shows "Waiting room"; no game being played
Window; the Multiplayer window shows "Your player"; no game being played
Window; the Multiplayer window shows "Waiting room"; no game being played
no menu; no game being played
Window; the Multiplayer window shows "Waiting room"; no game being played
Window; the Multiplayer window shows "Mods"; no game being played
Window; the Multiplayer window shows "Waiting room"; no game being played
'"$in_game"
want_join='Window; the Multiplayer window shows "Multiplayer"; no game being played
no menu; no game being played
Window; the Multiplayer window shows "Waiting room"; no game being played
Window; the Multiplayer window shows "Your player"; no game being played
Window; the Multiplayer window shows "Waiting room"; no game being played
no menu; no game being played
Window; the Multiplayer window shows "Waiting room"; no game being played
'"$in_game"

result=0
for who in host join; do
    log="$test/$who.log"
    seen="$(grep 'menu test: up: ' "$log" | sed -e 's/.*menu test: up: //' -e 's/; game clock .*//')"
    if [ "$who" = host ]; then want="$want_host"; else want="$want_join"; fi
    problems=
    if [ "$seen" != "$want" ]; then
        problems="
what is up differs from a game alone:
$(printf '%s\n' "$want" > "$test/escape-want.txt"; printf '%s\n' "$seen" > "$test/escape-seen.txt"; diff "$test/escape-want.txt" "$test/escape-seen.txt")"
    fi
    # The two looks under the first pause menu: the game's clock must have gone on between them (connected).
    clocks="$(grep 'menu test: up: PauseOverlay' "$log" | head -2 | sed 's/.*game clock //')"
    first="$(printf '%s\n' "$clocks" | sed -n 1p)"; second="$(printf '%s\n' "$clocks" | sed -n 2p)"
    if [ -z "$second" ] || ! awk "BEGIN { exit !($second > $first) }"; then
        problems="$problems
the game's clock did not go on under the pause menu (${first:-none}, ${second:-none})"
    fi
    failed="$(grep -c 'Exception\|could not do\|a frame failed' "$log")"
    [ "$failed" -gt 0 ] && problems="$problems
$failed line(s) with Exception, a step not done or a failed frame"
    if [ -z "$problems" ]; then
        echo "test-escape: $who PASS"
    else
        echo "test-escape: $who FAIL$problems"
        result=1
    fi
done
exit $result
