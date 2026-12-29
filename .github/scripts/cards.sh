#!/usr/bin/env bash
# Temporary: what the media cards do, step by step.
P=$(adb shell pm list packages | grep teldra | grep -v test | head -1 | sed 's/package://' | tr -d '\r')
say() { echo "$*"; echo "$*" >> /tmp/cards.txt; }
rig() { adb shell "am start -W -n $P/com.drdisagree.teledrive.rig.CardRig --es do $1" >/dev/null; sleep "${2:-5}"; }
API=$(adb shell getprop ro.build.version.sdk | tr -d '\r'); mkdir -p /tmp/shots; N=100
adb root >/dev/null; sleep 5; adb wait-for-device
adb shell pm grant "$P" android.permission.POST_NOTIFICATIONS
adb shell settings put system screen_off_timeout 600000; adb shell locksettings set-disabled false; adb shell settings put secure lock_screen_lock_after_timeout 0
adb shell settings put secure lock_screen_show_notifications 1; adb shell settings put secure lock_screen_allow_private_notifications 1
rig home 8
U=$(adb shell stat -c %u "/data/data/$P" | tr -d '\r')
adb push /tmp/rig.mp4 "/data/data/$P/files/rig.mp4" >/dev/null; adb shell "chown $U:$U /data/data/$P/files/rig.mp4; restorecon /data/data/$P/files/rig.mp4"
look() { # what the notifications, the sessions and the system say
  N=$((N+1))
  say "  [$1] cards: $(adb shell dumpsys notification --noredact | tr -d '\r' | awk -v p="pkg=$P" '/NotificationRecord\(/{on=index($0,p)>0; r=$0} on&&/^ *flags=/{match(r,/id=[0-9]+/);i=substr(r,RSTART,RLENGTH);f=$1} on&&/android.title=/{sub(/.*android.title=/,"");print i" "f" "$0}' | sort -u | tr '\n' ';') | $(adb shell dumpsys media_session | tr -d '\r' | grep -oE 'state=(PLAYING|PAUSED|NONE|BUFFERING)\([0-9]\)' | tr '\n' ' ')"
  adb shell dumpsys activity service com.android.systemui/.SystemUIService 2>/dev/null | tr -d '\r' > /tmp/s.txt
  say "      system: $(grep -oE '\|(51|52|1101|1102|1201|1202)\||[ (,](active|resumption)=[a-z]+|song=[^,]*|isPlaying=[a-z]+' /tmp/s.txt | uniq | head -16 | tr '\n' ' ')"
  adb exec-out screencap -p > "/tmp/shots/$N-$1.png"; }
lock() { adb shell input keyevent POWER; sleep 6; adb shell input keyevent WAKEUP; sleep 4; }
unlock() { adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; sleep 3; }
drag() { for y in 700 850; do adb shell input touchscreen swipe 900 $y 80 $y 250; sleep 3; done; }
kill9() { adb shell "kill -9 \$(pidof $P)"; sleep 4; }
fresh() { unlock; adb shell am force-stop "$P"; sleep 2; say "== $1"; }
adb logcat -c

fresh "A: music paused, app killed by the phone, then a film"
rig music 6; adb shell input keyevent MEDIA_PAUSE; sleep 3; adb shell input keyevent HOME; sleep 2; look A1-music-paused; kill9; look A2-killed
rig home 6; look A3-reopened; rig film 8; lock; look A4-film; drag; look A5-swiped; lock; look A6-next-lock
adb shell input keyevent MEDIA_PAUSE; sleep 4; look A7-paused; drag; look A8-swiped; lock; look A9-next-lock
fresh "B: music paused, then a film"
rig music 6; adb shell input keyevent MEDIA_PAUSE; sleep 3; rig film 8; lock; look B1-film; unlock; rig shut 4; look B2-closed; lock; look B3-locked; unlock
rig music 6; look B4-music-again
fresh "C: music playing, then a film"
rig music 6; rig film 8; lock; look C1-film
fresh "D: a film in VLC after music"
rig music 6; adb shell input keyevent MEDIA_PAUSE; sleep 3; rig vlc 10; lock; look D1-vlc; adb shell input keyevent MEDIA_PAUSE; sleep 3; look D2-paused; adb shell input keyevent MEDIA_PLAY; sleep 4; look D3-playing; drag; lock; look D4-swiped-next-lock; unlock; rig shut 4; look D5-closed
fresh "E: casting"
rig cast 6; lock; look E1-cast; drag; look E2-swiped; lock; look E3-next-lock; adb shell input keyevent MEDIA_PAUSE; sleep 4; look E4-paused; drag; look E5-swiped; lock; look E6-next-lock
fresh "F: the service of the film is stopped by the phone"
rig film 8; adb shell input keyevent MEDIA_PAUSE; sleep 3; adb shell input keyevent HOME; sleep 2; adb shell am stopservice "$P/com.drdisagree.teledrive.core.video.VideoSessionService" >/dev/null; sleep 4; look F1-stopped; rig nothing 5; look F2-back; lock; look F3-locked
fresh "G: music swiped"
rig music 6; lock; look G1-playing; drag; look G2-swiped; lock; look G3-next-lock; adb shell input keyevent MEDIA_PAUSE; sleep 4; look G4-paused; drag; look G5-swiped; lock; look G6-next-lock; lock; look G7-and-again
unlock
adb logcat -d | grep -E 'AndroidRuntime|FATAL' | head -20
adb logcat -d | grep -E ' (RIG|TeldraCard) ' | sed 's/^[0-9-]* //' | tail -60 | cut -c1-160 >> /tmp/cards.txt
split -l 14 /tmp/cards.txt /tmp/cards.part.
for f in /tmp/cards.part.*; do echo "::notice::$(sed -z 's/%/%25/g;s/\n/%0A/g' "$f")"; done
