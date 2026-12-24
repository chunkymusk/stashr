# Stashr for Android

Download videos and audio, keep them in playlists that fill themselves, and play everything offline.
For Android 8 and newer, on practically every phone made since 2017.

## Install

1. On your phone, open the [latest release](https://github.com/chunkymusk/stashr/releases/latest) and tap `Stashr-x.y.z-android.apk`.
2. Open the downloaded file. The first time, Android asks to allow installs from your browser: tap **Settings**, switch it on, go back.
3. If Google Play Protect asks, choose **More details → Install anyway**. It asks because Stashr isn't in the Play Store.

**On a Samsung phone**, if the install is blocked, turn off **Settings → Security and privacy → Auto Blocker**, install, and turn it back on.

**Update:** Stashr tells you when there is a new version. Tap **Update now**. Your library, playlists and settings stay.

**Uninstall:** like any other app. Your downloaded files stay in the `Download/Stashr` folder.

## Use it

- **Share → Stashr** in YouTube, your browser or any other app. Or copy a link and tap **Paste**.
- **A playlist like "caseoh vids":** Playlists → **+** → name it, turn on **Fill itself** and type `caseoh`. Every matching
  download goes in by itself, however the channel spells its name.
- **Music collects itself** in a playlist called Music. Delete that playlist if you don't want it.
- **Quality:** Max graphics (the best there is), Default (1080p) or Fast (720p).
- **Hold an item** in the library to select several.
- **Drag the handle** at the end of a row to reorder a playlist.
- **Turn your phone** sideways for full screen, and back for the normal player.
- **Double tap** the left or right side of a video to skip.
- Downloads continue in the background and pick up where they stopped.

## If something goes wrong

| What you see | What to do |
| --- | --- |
| "YouTube wants proof you're not a bot" | Turn off your VPN, or switch between Wi-Fi and mobile data |
| A video is choppy or won't play | Settings → Video → **Compatible**, then download it again |
| Downloads stop with the screen off | Some phones stop apps to save battery. Set Stashr to **Unrestricted** under Android's Settings → Apps → Stashr → Battery |

Only download what you have the right to download.

## Build it

You need JDK 17, the Android SDK (platform 35) and Gradle 8.9, or just Android Studio.

```
cd android
gradle assembleDebug
```

The version number comes from `package.json` in the folder above. `gradle -Pabis=x86_64 …` builds for an emulator.
[`android.yml`](../.github/workflows/android.yml) runs the unit tests, then uses the app on Android 8, 10 and 14 emulators:
downloading, converting, joining, pausing, playing, playlists and deleting.

## License

The Android app is released under the [GNU GPL, version 3](LICENSE), because it includes
[youtubedl-android](https://github.com/yausername/youtubedl-android) (GPL-3.0), which packs yt-dlp, Python, QuickJS and
FFmpeg for Android. The desktop app in the rest of this repository is MIT licensed. See [THIRD_PARTY_NOTICES](../THIRD_PARTY_NOTICES.md).
