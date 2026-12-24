<p align="center">
  <img src="build/icon.png" width="112" alt="Stashr icon">
</p>

<h1 align="center">Stashr</h1>

<p align="center">
  Save videos and music from the web, then watch them anywhere — even offline.<br>
  A clean, customizable downloader with a built-in library and player.
</p>

<p align="center">
  <a href="../../releases/latest"><b>⬇ Download for Windows</b></a> ·
  <a href="../../releases/latest"><b>⬇ Download for Mac</b></a> ·
  <a href="../../releases/latest"><b>⬇ Download for Android</b></a> ·
  <a href="#build-from-source">Build from source</a> ·
  <a href="#roadmap">Roadmap</a>
</p>

---

> **Version 2.0.** Playlists, a Music section, a mini player, new looks and an Android app. See the [changelog](CHANGELOG.md).

## Features

**Download**
- **Paste and go.** Works with YouTube, Vimeo, TikTok, SoundCloud, X, Twitch and [1,000+ sites](https://github.com/yt-dlp/yt-dlp/blob/master/supportedsites.md).
- **Video or audio.** Max graphics (up to 4K), Default (1080p) or Fast (720p), in MP4, MKV or WebM, or audio-only in MP3, M4A, Opus, FLAC or WAV. Shows the size of the file you will get.
- **Many links at once.** Paste a whole list and put them all in one playlist.
- **Whole playlists.** Pick which items to download, and turn them into a playlist of your own.
- **Download queue.** Parallel downloads, live speed and ETA, cancel and retry, plus taskbar progress.
- **Self-healing downloads.** If an attempt fails, Stashr retries on its own: without browser cookies, with other site clients, with any working format, and finally with a freshly updated engine. If your download folder is blocked (for example by macOS privacy settings), it saves to Movies/Videos → Stashr instead and tells you.
- **Fast and small.** Parallel fragment downloads beat per-connection throttling, and "Smaller files" (on by default) picks AV1/VP9, about half the size of H.264 at the same quality.
- **Check downloads.** Settings → About runs a real test of the engine, video tools, your save folder and YouTube.

**Music**
- **A place for songs.** Songs and music videos are collected by themselves and play with their cover, in a bar along the bottom.
- **Queue and playlists.** Tick songs to make a playlist, add to the queue, drag to reorder.

**Playlists**
- **Make your own**, drag to reorder, play all or shuffle, and export them for other players.
- **Let them fill themselves.** A playlist called "CaseOh vids" can collect every download with "caseoh" in the channel or title.
- **Add from anywhere:** while downloading, from the library (also several at once), from the player, or by dragging onto the sidebar.

**Library and player**
- **Mini player.** Keeps playing in the corner while you browse.
- **Up next.** See the queue, shuffle, repeat, or play something next.
- **Built-in player for everything.** Every video and song plays inside Stashr, never in another app. Formats the player can't read directly (AVI, WMV, AC-3/DTS audio, WMA and more) are converted on the fly.
- **Easy seeking.** Hover the seek bar to preview frames, drag to any spot, skip 10 seconds with the buttons, arrow keys or a double-click on either side of the picture, and pick from chapters.
- **Remembers your spot.** Every video and song resumes where you stopped, with a one-click "Start over". When something ends you get Replay and Up next, with optional autoplay.
- **Player extras.** Speed control, picture-in-picture, full screen, mouse-wheel volume, and media keys on your keyboard.
- **Details, even offline.** Each download saves its description, chapters, tags, views, likes and upload date. Open the details panel (I) to read them, click timestamps to jump, and see the file's resolution, frame rate and codecs.
- **Continue watching.** Videos you started sit at the top of the library, with how much time is left.
- **Works offline.** Thumbnails are saved locally, so your whole library looks and plays the same with no internet.
- **Organize.** Favorites, watched status and rename. Sort by date, title, length, size or channel. Filter by video, audio or favorites. Grid or list view with three card sizes.
- **Import your files.** "Scan folder" adds videos and music already in your download folder.
- **One-click folder.** Open your downloads folder straight from the library.

**Make it yours**
- Seven looks in light and dark, any accent color, corner and text styles, interface size, icons-only sidebar, start page, and switches for what the library shows.
- File-name patterns, subtitles, embedded thumbnails and metadata, SponsorBlock, speed limit, proxy and browser cookies.
- **Clipboard detection.** Copy a link, switch to Stashr, and it offers to fetch it. You can also drag a link onto the window.
- **Self-updating engine.** Uses [yt-dlp](https://github.com/yt-dlp/yt-dlp), which it downloads and keeps up to date. FFmpeg is bundled.

### Keyboard shortcuts

| Shortcut | Action |
| --- | --- |
| `Ctrl+K` | Search or jump anywhere |
| `Ctrl+N` | New playlist |
| `Ctrl+L` | Focus the link box |
| `Ctrl+V` | Paste and fetch (on the Download page) |
| `Ctrl+1` / `2` / `3` / `4` | Download / Library / Music / Settings |
| `Ctrl+F` | Search the library |
| `Space` or `K` | Player: play/pause |
| `←` `→` / `J` `L` | Player: back/forward 5 s / 10 s (hold Shift on arrows for 30 s) |
| `↑` `↓` / `M` | Player: volume / mute |
| `F` / `I` | Player: full screen / details panel |
| `N` / `P` | Player: next / previous |
| `S` / `R` / `Q` | Player: shuffle / repeat / up next |
| `<` `>` / `0`–`9` | Player: speed / jump to 0–90% |
| `Home` / `End` | Player: jump to start / end |
| `,` `.` | Player: step one frame (while paused) |
| Double-click left / right | Player: skip back / forward 10 s |
| `Esc` | Leave full screen, then shrink to the mini player |

## Install or update with one command

Removes the old version, installs the newest one and opens it. Your library, playlists, settings and files stay. Each download is checked against its published fingerprint first.

**Windows** (PowerShell):
```powershell
irm https://raw.githubusercontent.com/chunkymusk/stashr/main/install.ps1 | iex
```

**Mac with Apple Silicon** (Terminal):
```bash
curl -fsSL https://raw.githubusercontent.com/chunkymusk/stashr/main/install.sh | bash
```

## Install by hand

**Windows:** download `Stashr-Setup-x.y.z.exe` (or the no-install `Stashr-Portable-x.y.z.exe`) from [**Releases**](../../releases/latest). The app isn't code-signed yet, so SmartScreen may warn you. Click **More info → Run anyway**.

**Mac (Apple Silicon):** download `Stashr-x.y.z-mac-arm64.dmg`, open it, and drag Stashr into Applications. Stashr isn't notarized by Apple yet, so approve it once:
1. Open Stashr. macOS says it can't verify the app. Click **Done**.
2. Open **System Settings → Privacy & Security**, scroll down, and click **Open Anyway** next to Stashr.
3. Open Stashr again and click **Open Anyway**. After that it opens normally.

On first launch Stashr downloads the yt-dlp engine (about 18 MB) and checks it against the checksums published with the release, which takes a few seconds. It updates itself daily, since sites change often.

**Android 8 or newer:** download `Stashr-x.y.z-android.apk` on your phone and open it. Android asks once to allow installs from your browser. More in [`android/`](android/README.md).

Stashr tells you when a new version is out (Settings → Behavior turns this off). On Windows, **Update now** installs it.

## If YouTube says it's limiting downloads

Two different problems show up as "the site is limiting downloads", and they have different fixes:

- **"Limiting requests" (HTTP 429):** the site is throttling your connection. Wait several minutes, switch network, or lower **Settings → Downloads → Simultaneous downloads** to 1.
- **"Confirm you're not a bot":** very common on VPNs and shared networks. Switch to another VPN server (or turn it off for this), then if it persists open YouTube in your browser, play the video, and turn on **Settings → Network → Use cookies from browser**. Chrome-based browsers may show a Keychain prompt; Safari needs Full Disk Access for Stashr. Cookies tie downloads to your account, so use them only when needed.

**Settings → About → Run check** shows which step fails.

## Uninstall

- **Any platform:** Settings → About → **Uninstall Stashr**. You can choose to also delete settings and the library list. Your downloaded videos and music are always kept.
- **Windows:** or use Settings → Apps → Installed apps → Stashr → Uninstall.
- **Mac:** or drag Stashr from Applications to the Trash.

## Build from source

Requires [Node.js](https://nodejs.org) 20 or newer.

```bash
npm install
npm start            # run in development
npm run dist:win     # build installer + portable .exe into dist/
npm run dist:mac     # build .dmg (run on a Mac)
```

Checks:
- `npm test` runs the automated tests (no network or Electron window needed).
- `npm run test:e2e` starts the real app and checks it through the same bridge the UI uses (Linux needs `xvfb`; elsewhere run `npx electron scripts/e2e.js`).
- `npm run preview` opens the interface in a browser with demo data, handy for UI work.
- `npx electron scripts/smoke-test.js` runs the download engine end to end without the UI (needs the network).
- `npx electron scripts/library-test.js <folder>` tests folder import, thumbnails and library edits.

### Releasing

Push a version tag. GitHub Actions builds Windows and macOS and attaches the files to a GitHub Release:

```bash
npm version patch
git push --follow-tags
```

The Mac build is ad-hoc signed. To produce a notarized build once you have an Apple Developer ID, set `CSC_LINK`, `CSC_KEY_PASSWORD`, `APPLE_ID`, `APPLE_APP_SPECIFIC_PASSWORD` and `APPLE_TEAM_ID` (as repository secrets for the release workflow, or in your shell) and run `npm run dist:mac:signed`.

### Project page

The landing page lives in [`docs/`](docs/index.html). To turn it on, go to **Settings → Pages → Deploy from branch → `main` / `docs`**.

## Project structure

```
src/
  main/        Electron main process (engine, queue, library, media, settings and their validation, IPC)
  preload.js   Secure bridge exposed to the UI as window.api
  renderer/    UI (plain HTML/CSS/JS, no build step)
test/          Automated tests (npm test)
docs/          GitHub Pages landing page
scripts/       Icon generator, packaging hook, preview server and end-to-end tests
```

## Roadmap

- [x] Windows app
- [x] macOS build (Apple Silicon, ad-hoc signed)
- [x] In-app player and offline library
- [x] Verified engine downloads, validated settings, automated tests, new-version notice
- [ ] Signed and notarized builds (support is in place; needs an Apple Developer ID)
- [ ] Automatic updates (after signing)
- [ ] Linux AppImage
- [x] Playlists
- [x] Android app
- [ ] Browser extension: "Send to Stashr"
- [ ] Scheduled and channel-subscription downloads

## Responsible use

Stashr is a front end for yt-dlp. Only download content you own or have permission to save, and follow each website's terms of service and your local copyright laws.

## License

[MIT](LICENSE). Bundled and downloaded components keep their own licenses, including FFmpeg's GPL: see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
