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
say "== Paused for 5 minutes with the app idle, then Play from outside"
rig open 5; adb shell input keyevent HOME; sleep 2; adb shell input keyevent MEDIA_PAUSE; sleep 5
adb shell input keyevent SLEEP; sleep 290; cards "paused 5 min"
say "  process: $(adb shell dumpsys activity processes | tr -d '\r' | grep -E "isFrozen|$P" | grep -iE 'frozen|Proc #' | head -4 | tr '\n' ' ')"
adb shell input keyevent MEDIA_PLAY; sleep 6; cards "play"
adb logcat -d | grep -E ' RIG ' | sed 's/.*RIG *: //' | while read -r l; do echo "  log: $l" >> /tmp/cards.txt; done
adb logcat -d | grep -E 'AndroidRuntime|FATAL' | head -20
split -l 12 /tmp/cards.txt /tmp/cards.part.
for f in /tmp/cards.part.*; do echo "::notice::$(sed -z 's/%/%25/g;s/\n/%0A/g' "$f")"; done
