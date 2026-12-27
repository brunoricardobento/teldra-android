#!/usr/bin/env bash
# Temporary: what the media cards do, step by step.
P=$(adb shell pm list packages | grep teldra | grep -v test | head -1 | sed 's/package://' | tr -d '\r')
say() { echo "$*"; echo "$*" >> /tmp/cards.txt; }
rig() { adb shell "am start -W -n $P/com.drdisagree.teledrive.rig.CardRig --es do $1" >/dev/null; sleep "${2:-4}"; }
cards() {
  say "  [$1] cards: $(adb shell dumpsys notification --noredact | tr -d '\r' | awk -v p="pkg=$P" '/NotificationRecord\(/{on=index($0,p)>0} on&&/^ *flags=/{f=$0} on&&/android.title=/{sub(/^ */,"");sub(/^ */,"",f);print $0" "f}' | sort -u | tr '\n' ';')"
  say "  [$1] services: $(adb shell dumpsys activity services "$P" | tr -d '\r' | grep -oE 'ServiceRecord\{[^}]*|isForeground=[a-z]*' | sed 's/.*\///' | tr '\n' ' ')"
  say "  [$1] playing: $(adb shell dumpsys media_session | tr -d '\r' | grep -E 'state=PlaybackState' | grep -oE 'state=[A-Z]+\([0-9]\)|state=[0-9]+, position' | tr '\n' ' ')"
}
START=$(date +%s)
adb shell pm grant "$P" android.permission.POST_NOTIFICATIONS
adb logcat -c
frozen() { say "  [$1] frozen: $(adb shell dumpsys activity processes | tr -d '\r' | awk -v p=":$P/" '/ProcessRecord\{/&&/^ *\*/{on=index($0,p)>0} on&&/isFrozen=/{match($0,/isFrozen=[a-z]*/);print substr($0,RSTART,RLENGTH)}' | tr '\n' ' ') pid $(adb shell pidof "$P" | tr -d '\r')"; }
state() { say "  [$1] $(adb shell dumpsys media_session | tr -d '\r' | grep -A12 'teldra-video' | grep -oE 'state=[A-Z]+\([0-9]\)' | head -1)"; }
paused() { adb shell am force-stop "$P"; sleep 1; rig open 5; adb shell input keyevent HOME; sleep 2; adb shell input keyevent MEDIA_PAUSE; sleep 4; }
tap() {
  adb shell cmd statusbar expand-notifications; sleep 3
  adb exec-out uiautomator dump /dev/tty > /tmp/ui.xml 2>/dev/null
  B=$(tr '>' '\n' < /tmp/ui.xml | grep -iE 'content-desc="(Play|Reproduzir)' | grep -oE 'bounds="[^"]*"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- $B; [ -n "$4" ] && adb shell input tap $((($1+$3)/2)) $((($2+$4)/2))
  say "  play button at: ${B:-not found}"; sleep 6; adb shell cmd statusbar collapse
}
wake() { adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; sleep 3; }
say "== Paused, screen off for 5 minutes, then Play on the card (nothing forced)"
paused; adb shell input keyevent SLEEP; sleep 295; frozen "5 min"; state "5 min"; wake; cards "5 min"; tap; frozen after; state after
say "== Paused, screen on for 100 s, then Play on the card"
paused; sleep 95; frozen "100 s"; tap; frozen after; state after
adb logcat -d | grep -E ' RIG ' | sed 's/.*RIG *: //' | while read -r l; do echo "  log: $l" >> /tmp/cards.txt; done
adb logcat -d | grep -E 'AndroidRuntime|FATAL' | head -20
split -l 12 /tmp/cards.txt /tmp/cards.part.
for f in /tmp/cards.part.*; do echo "::notice::$(sed -z 's/%/%25/g;s/\n/%0A/g' "$f")"; done
