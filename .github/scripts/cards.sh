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
say "== A. A film from the TV was saved as if it were music; another video opens and closes"
rig seed 2; rig open 5; cards "video open"; rig close 8; cards "video closed"
adb shell am force-stop "$P"; sleep 2; rig none 3
say "== B. Video paused, then swiped away"
rig open 5; adb shell input keyevent HOME; sleep 2; adb shell input keyevent MEDIA_PAUSE; sleep 5; cards "paused"
adb shell cmd notification allow_listener "$P/com.drdisagree.teledrive.rig.CardRigListener"; sleep 3
adb shell am broadcast -n "$P/com.drdisagree.teledrive.rig.CardRigDismiss" >/dev/null; sleep 4; cards "swiped"
adb shell cmd notification disallow_listener "$P/com.drdisagree.teledrive.rig.CardRigListener"
adb shell am force-stop "$P"; sleep 2; rig none 3
say "== C. Paused, app left alone, then Play from outside"
rig open 5; adb shell input keyevent HOME; sleep 2; adb shell input keyevent MEDIA_PAUSE; sleep 90; cards "paused 90 s"
adb shell input keyevent MEDIA_PLAY; sleep 5; cards "play"
adb shell am force-stop "$P"; sleep 2; rig none 3
say "== D. Paused, then the video closes"
rig open 5; adb shell input keyevent MEDIA_PAUSE; sleep 3; cards "paused"; rig close 6; cards "closed"
adb logcat -d | grep -E ' RIG ' | sed 's/.*RIG *: //' | while read -r l; do echo "  log: $l" >> /tmp/cards.txt; done
adb logcat -d | grep -E 'AndroidRuntime|FATAL' | head -20
split -l 12 /tmp/cards.txt /tmp/cards.part.
for f in /tmp/cards.part.*; do echo "::notice::$(sed -z 's/%/%25/g;s/\n/%0A/g' "$f")"; done
