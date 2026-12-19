# Teldra for Android

**Your Telegram channels and your Google Drive as drives on your phone. Free and open source.**

This is the Android app of [Teldra](https://github.com/brunoricardobento/Teldra), the desktop program for Windows and Linux. Both use the same Telegram drives and the same encryption, so a file you upload on your PC opens on your phone and the other way round.

> Teldra is an independent project. It is not affiliated with Telegram, Google or the authors of TeleDrive.

## What it does

- **Telegram as a drive**, with unlimited space, folders and files over 2 GB, in the TeleDrive format.
- **Several drives**, one per Telegram channel, plus **Google Drive**.
- **Encryption** compatible with Teldra for PC and with the TeleDrive app, with an optional key per drive.
- **Music player** with an "Up next" queue, lyrics (.lrc), playlists (.m3u8), sleep timer and lock-screen controls.
- **Video player** based on VLC, which opens formats the phone cannot play by itself, with subtitles.
- **Gallery** with photos, videos and music from every drive.
- **Cast to your TV** (Chromecast), with subtitles and conversion for videos the TV cannot play.
- **Your drives in other apps**, through Android's file picker.
- **Telegram proxy** for countries where Telegram is blocked.
- **8 languages**: English, Portuguese (Portugal and Brazil), Spanish, Italian, Russian, Indonesian and Simplified Chinese.

## Screenshots

<p>
<img src="docs/screenshots/01-home.jpg" width="200" alt="Home: space on active drives and shortcuts">
<img src="docs/screenshots/02-files.jpg" width="200" alt="Files">
<img src="docs/screenshots/03-gallery.jpg" width="200" alt="Gallery with photos">
<img src="docs/screenshots/04-music-player.jpg" width="200" alt="Music player">
</p>
<p>
<img src="docs/screenshots/05-queue.jpg" width="200" alt="Music queue">
<img src="docs/screenshots/07-subtitles.jpg" width="200" alt="Subtitle menu">
</p>
<p><img src="docs/screenshots/06-video.jpg" width="620" alt="Video player with controls"></p>

<sub>Sample media: Blender Foundation open movies (CC BY 3.0), music by Kevin MacLeod (incompetech.com, CC BY 3.0), photos CC0 from Wikimedia Commons.</sub>

## Install

Download **Teldra-Android.apk** from this repository's [latest release](../../releases/latest) (the same file is in the [Teldra release](https://github.com/brunoricardobento/Teldra/releases/latest)) and open it on your phone. Android asks you to allow installing apps from your browser or file manager the first time. Requires Android 8.0 or newer.

The app checks that same page for new versions and offers to update itself.

Teldra installs next to the original TeleDrive app without replacing it.

## First run

Teldra needs your own Telegram API credentials, which are free:

1. Sign in at [my.telegram.org](https://my.telegram.org) and open **API development tools**.
2. Create an app (any name). The page shows an **api_id** and an **api_hash**.
3. Enter them in Teldra and sign in with your phone number.

For Google Drive, the app walks you through creating your own OAuth credential.

## Build from source

    ./gradlew :android:assembleDebug

The APK is written to `android/build/outputs/apk/debug/`, signed with your local debug key, so it cannot update the official app. The official APK, signed with Teldra's own key, is in this repository's [Releases](../../releases/latest) and in the [Teldra releases](https://github.com/brunoricardobento/Teldra/releases/latest).

## Support the project

If Teldra is useful to you, you can buy me a coffee at [ko-fi.com/brunoricardobento](https://ko-fi.com/brunoricardobento).

## Origin and credits

Teldra for Android is a fork of [TeleDrive](https://github.com/Mahmud0808/TeleDrive) by Mahmud0808 (DrDisagree), licensed under the Apache License 2.0. Thank you for the solid base. The original README is kept in [README.TeleDrive.md](README.TeleDrive.md), and the full history of the original project is in this repository's git log. See [NOTICE](NOTICE) for what changed.

The Simplified Chinese translation was reviewed by **爱分享** ([YouTube](https://www.youtube.com/@%E7%88%B1%E5%88%86%E4%BA%AB)). Thank you for the careful work!

## License

Apache License 2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE). The desktop Teldra is a separate project under the MIT license.
