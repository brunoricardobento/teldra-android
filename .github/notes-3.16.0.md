**Download:** `Teldra-Android.apk` below (Android 8.0 or newer), signed with Teldra's own key. It installs over the version you have.

**Casting to a Chromecast**
- `.mkv` files now play. When the Chromecast cannot play the sound (AC-3, E-AC-3, DTS), the phone converts only the sound and sends the picture as it is.
- Choose the audio track while casting.
- Subtitles inside the film can be shown on the TV, as well as `.srt` and `.vtt` files.
- The phone is a full remote: previous and next, volume, sleep timer, subtitles and audio track. The volume keys change the TV's volume.
- One notification that controls the TV. Opening the app from it no longer restarts the film.
- Stopping the cast continues on the phone, from the same point.
- Back during casting goes straight to the "Casting to…" bar.

**Casting to DLNA TVs (new)**
- Send videos to Samsung, LG and other DLNA TVs on your network, with `.srt` and `.vtt` subtitles. You can add a TV by its IP address.

**Video player**
- Leaving the app keeps the video in a floating window. Closing that window closes the video.
- The video pauses when another app starts playing.
- A subtitle file next to the video comes before the subtitles inside it.
- The screen lock also blocks the Back button and swiping to another video.

**Files and drives**
- Each file shows its drive and key. You choose the drive an upload goes to, and files sent from a folder go to that folder's drive.
- Files open as a list by default.
- Moving or renaming a folder no longer edits the caption of every file, so Telegram pauses less.
- Fixed: the app could run out of memory while reading a large drive, and the progress bar could get stuck.
- Turning a drive off stops reading it.

**Under the hood**
- Libraries updated.

**Known limits**
- On older Chromecasts, changing the subtitle, its position or its delay reloads the film at the same point. A subtitle from inside the film can take a minute or more to appear the first time.
- Image subtitles (PGS, VobSub) cannot be sent to the Chromecast.
- Videos whose picture the Chromecast cannot play (HEVC, for example) are converted by the phone, which takes more battery.
