'use strict';
const path = require('path');
const { app } = require('electron');

function defaultSettings() {
  return {
    // Appearance
    theme: 'system', // system | light | dark
    accent: '#10b981',
    density: 'comfortable', // comfortable | compact
    libraryView: 'grid', // grid | list
    cardSize: 'medium', // small | medium | large
    palette: 'stashr', // color set, see [data-palette] in styles.css
    corners: 'rounded', // sharp | rounded | soft
    font: 'system', // system | readable | serif | mono
    uiScale: 100, // percent, 80 to 140
    sidebar: 'full', // full | compact
    startPage: 'download', // download | library | music | last
    showContinue: true,
    showBadges: true,
    showDetails: true,
    reduceMotion: false,
    hardwareDecode: true,
    resumePlayback: true,
    autoplayNext: false,
    miniPlayer: true,
    skipSeconds: 10, // 5 | 10 | 15 | 30

    // Downloads
    downloadDir: path.join(app.getPath('downloads'), 'Stashr'),
    mode: 'video', // video | audio
    videoQuality: '1080', // best (Max graphics) | 1080 (Default) | 720 (Fast)
    videoContainer: 'mp4', // mp4 | mkv | webm
    videoCodec: 'efficient', // efficient (AV1/VP9, smaller) | compatible (H.264)
    audioFormat: 'mp3', // mp3 | m4a | opus | flac | wav
    audioQuality: '0', // yt-dlp VBR scale, 0 = best
    filenameTemplate: '%(title)s [%(id)s].%(ext)s',
    concurrency: 2,

    // Processing
    embedThumbnail: true,
    embedMetadata: true,
    embedChapters: true,
    subtitles: false,
    subLangs: 'en',
    sponsorblock: false,

    // Network
    rateLimit: '',
    proxy: '',
    cookiesBrowser: 'none',

    // Behavior
    autoMusic: true, // collect music in a playlist of its own
    clipboardWatch: true,
    notifications: true,
    checkAppUpdates: true,
    lastAppUpdateCheck: 0,

    // Engine
    autoUpdateEngine: true,
    lastEngineCheck: 0,
    ytdlpPath: '',
    ffmpegPath: '',

    // Which video decoding setup works on this computer (see video-check.js)
    videoCheck: null,

    // Window
    windowBounds: null,
  };
}

module.exports = { defaultSettings };
