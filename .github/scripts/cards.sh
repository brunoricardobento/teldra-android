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
playing() { adb shell dumpsys media_session | tr -d '\r' | grep -oE 'state=(PLAYING|PAUSED)\([0-9]\)' | tr '\n' ' '; }
seen() { adb exec-out uiautomator dump /dev/tty > /tmp/ui.xml 2>/dev/null; tr '>' '\n' < /tmp/ui.xml > /tmp/ui.txt; grep -c "text=\"$TITLE" /tmp/ui.txt; }
row() { say "  [$1] on screen: $(seen) | flags: $(adb shell dumpsys notification --noredact | tr -d '\r' | awk -v p="pkg=$P" '/NotificationRecord\(/{on=index($0,p)>0; r=$0} on&&/^ *flags=/{match(r,/id=[0-9]+/);print substr(r,RSTART,RLENGTH)" "$1}' | sort -u | tr '\n' ' ') | $(playing)"; }
swipe() {
  Y=$(grep "text=\"$TITLE" /tmp/ui.txt | grep -oE 'bounds="[^"]*"' | head -1 | grep -oE '[0-9]+' | sed -n 2p); say "  swipe at y=${Y:-none}"
  [ -n "$Y" ] && adb shell input swipe 950 "$((Y+20))" 60 "$((Y+20))" 150; sleep 4; }
lock() { adb shell input keyevent POWER; sleep 8; adb shell input keyevent WAKEUP; sleep 4; say "  locked: $(adb shell dumpsys window | tr -d '\r' | grep -oE "mDreamingLockscreen=[a-z]+|isKeyguardShowing=[a-z]+" | sort -u | tr "\n" " ")"; }
sysui() { adb shell dumpsys activity service com.android.systemui/.SystemUIService 2>/dev/null | tr -d '\r' > /tmp/s.txt; say "  [$1] system: $(grep -oE '\|(1101|1102|1201|1202)\||[ (,]active=[a-z]+|isClearable=[a-z]+|isPlaying=[a-z]+' /tmp/s.txt | uniq | head -12 | tr '\n' ' ')"; adb exec-out screencap -p > "/tmp/shots/$API-$W-$1.png"; }
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r'); mkdir -p /tmp/shots
drag() { adb shell input touchscreen swipe 900 "$1" 80 "$1" 250; sleep 3; }
adb shell settings put system screen_off_timeout 600000; adb shell locksettings set-disabled false; adb shell settings put secure lock_screen_lock_after_timeout 0
adb shell settings put secure lock_screen_show_notifications 1; adb shell settings put secure lock_screen_allow_private_notifications 1
for W in open music; do
  adb shell am force-stop "$P"; adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; sleep 2
  say "== $W"
  rig $W 6; lock; sysui 1-playing; for y in 700 850; do drag $y; done; sysui 2-swiped; lock; sysui 3-nextlock
  adb shell input keyevent MEDIA_PAUSE; sleep 4; sysui 4-paused; for y in 700 850; do drag $y; done; sysui 5-paused-swiped; lock; sysui 6-paused-nextlock
  row end
  adb shell wm dismiss-keyguard; sleep 2; adb shell input keyevent MEDIA_PLAY; sleep 3; listener allow_listener
  for t in 1 2 3; do adb shell am broadcast -n "$P/com.drdisagree.teledrive.rig.CardRigDismiss" >/dev/null; sleep 4; done; row "playing, swiped with a signal 3 times"
  adb shell input keyevent MEDIA_PAUSE; sleep 3; row paused; adb shell am broadcast -n "$P/com.drdisagree.teledrive.rig.CardRigDismiss" >/dev/null; sleep 5; row "paused, swiped with a signal"; listener disallow_listener; sleep 2
done
adb logcat -d | grep -E ' RIG ' | sed 's/.*RIG *: //' | while read -r l; do echo "  log: $l" >> /tmp/cards.txt; done
adb logcat -d | grep -E 'AndroidRuntime|FATAL' | head -20
split -l 12 /tmp/cards.txt /tmp/cards.part.
for f in /tmp/cards.part.*; do echo "::notice::$(sed -z 's/%/%25/g;s/\n/%0A/g' "$f")"; done
