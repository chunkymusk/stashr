# Changelog

## 2.0.0

The big one: playlists, a player that keeps going while you browse, far more ways to make Stashr yours, and an Android app.

### New
- **Playlists.** Make as many as you like, drag to reorder, play all or shuffle, export for other players (.m3u8).
- **Playlists that fill themselves.** Give one a word, like "caseoh", and matching downloads go in by themselves,
  however the channel spells its name. What you already have is added right away.
- **Music collects itself.** Stashr recognises songs and music videos and puts them in a Music playlist. Don't want it? Delete the
  playlist or turn it off in Settings.
- **Music section.** All your songs in one place, with covers, search and playlists you put together by ticking songs. Songs play in a bar
  along the bottom with previous, play, next, shuffle and repeat. Music videos show their cover there, and one button shows the video.
- **Queue.** "Add to queue" on any song or video. Drag to reorder, remove, or clear it.
- **Simple on top, more when you want it.** Settings show what most people need; the rest is behind "More options", and search finds all of it.
- **Filter by site** in the library, once you have downloads from more than one.
- **Simple quality choice:** Max graphics (up to 4K), Default (1080p) or Fast (720p), instead of a list of resolutions.
- **Many links at once.** Paste a whole list of links and they load together, ready to go into a playlist. Every playlist has an "Add links" button too.
- **Add to playlist while downloading.** Pick or create a playlist next to the quality. A whole web playlist can become one of yours.
- **Mini player.** Go back while something plays and it continues in the corner.
- **Up next.** See and jump around the play queue, with shuffle, repeat and "Play next". Playlists continue by themselves.
- **Select several items** to add to a playlist, favorite, mark watched or delete together.
- **Search everything with Ctrl+K:** videos, playlists, pages and settings. Press ? for all shortcuts.
- **Seven looks**, corner styles, text styles, interface size, icons-only sidebar, start page, skip length, and switches for
  the labels and rows on the library page. Settings now has sections and a search box.
- **Update now** on Windows: downloads, checks and installs the new version, then reopens. One-line update commands for Windows and Mac.
- **Android app** for Android 8 and newer: share a link to Stashr from any app, video or audio in the quality you pick, playlists that
  fill themselves, background downloads that pick up where they stopped, a player with small window and background sound, and the same looks.
  See [`android/`](android/README.md).

### Faster and more exact
- Downloads start sooner: the lookup you just did is reused instead of asking the site a second time.
- The quality menu shows the real size of the file you will get ("~" marks estimates), and progress covers the whole file.
- Audio files are up to 1 MB smaller, because covers are saved as JPG.

### Fixed
- **Many sites failed with "Cannot read properties of undefined"**: SoundCloud, X, Dailymotion, Twitch clips, Bandcamp, Instagram, TED and others work again.
- Big libraries scroll smoothly: with 2,000 items the library page opens about four times faster.
- **MKV downloads failed at the last step** when covers were turned on.
- **Downloading a second quality of the same video gave you the first file again.** Each quality now gets its own file.
- **Fewer "graphics driver" errors on Windows.** On first launch Stashr plays a tiny hidden test clip, and if the graphics
  chip can't decode it, switches to a setup that can. You no longer have to do that by hand.
- **Shorts, TikToks and other tall videos came out blurry.** "1080p" gave 608 × 1080; now it gives the full 1080 × 1920.
- A dead link now says so (404) instead of blaming your internet connection.
- Downloading a video again keeps its star, watched mark and place in playlists.

### Changed
- The last traces of the old name are gone: the project is now `chunkymusk/stashr` and Windows installs to `Programs\Stashr`.
  Your library and settings carry over. Old links still work.

## 1.4.0

A reliability and safety overhaul, based on a full code review. No change to how downloads look or work
when everything is fine; the difference shows when something goes wrong.

### Fixed
- **Rate limits and "confirm you're not a bot" no longer make things worse.** A 429 now stops after one attempt
  and a bot check after the cookie step, instead of 6+ launches that hit the site harder. The two problems now
  have separate, honest messages, and the cookie setting explains it is the usual fix on a VPN.
- **A damaged `library.json` no longer wipes your library.** Stashr keeps a backup copy, restores from it on
  the next launch, and keeps the damaged file next to it (`.corrupt-…`) instead of overwriting it.
- **The Proxy setting now covers everything.** The engine download, update check and thumbnail fetches go
  through it too, not just yt-dlp.
- **A second copy of Stashr no longer half-starts.** It stops immediately and brings the first one forward.

### Security
- **The yt-dlp download is verified** against the SHA-256 checksums published with each release, and is
  refused if the checksum is missing or does not match.
- **Settings are checked in the app, not trusted from the window.** Every value is validated; the yt-dlp and
  FFmpeg program paths can only be set with the Choose button (a native file dialog); file name patterns can
  no longer point outside the download folder.
- **"Open folder" only opens folders Stashr knows about** and no longer creates arbitrary folders.
- **Fewer powers in the app binary:** Node environment-variable and `--inspect` injection are switched off, and
  the app only loads code from its packed archive. (Run-as-Node stays on: yt-dlp's YouTube support needs it.)
- **The window is denied every permission it doesn't need** (location, camera, notifications from pages and
  so on). Full screen and copy-to-clipboard still work.
- **The demo backend (`mock-api.js`) is no longer shipped** in the app.

### Added
- **New-version notice.** Stashr checks GitHub once a day (turn it off in Settings → Behavior) and tells you
  when a newer version exists. It never installs anything by itself. Settings → About → Updates checks on demand.
- **`npm test`**: 36 automated tests for error handling, retry behaviour, checksum verification, settings
  validation, library storage and more, run on every push. `npm run test:e2e` drives the real app.
- **`npm run preview`**: a browser preview of the interface with demo data.
- **Developer ID signing and notarization support** (`npm run dist:mac:signed`), ready for when an Apple
  Developer certificate is available. See `electron-builder.signed.js`.
- `THIRD_PARTY_NOTICES.md` with the licenses of bundled components, including FFmpeg's GPL.

### Improved
- Library refreshes remember file checks for a few seconds, and playback positions are saved at most every
  five seconds instead of rewriting the whole library file each time.
- Custom yt-dlp path uses a Choose button, with "Use built-in" to go back.
- Build tooling dependencies updated; the app's own dependency audit is clean.
