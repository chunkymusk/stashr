'use strict';
/**
 * Finds a video decoding setup that works on this computer, without asking anyone.
 *
 * Some Windows graphics drivers fail on every video in Chromium (seen with an NVIDIA RTX card next to an
 * AMD chip). The decoder can only be chosen while the app starts, so on the first launch, and again after a
 * driver or app update, Stashr plays a tiny hidden clip. If that fails it restarts itself on the next setup:
 * normal → the energy-saving graphics chip → software. This happens before the window is shown.
 */
const path = require('path');
const { BrowserWindow } = require('electron');

const MAX_RESTARTS = 4;
const MODES = ['auto', 'lowpower', 'software'];

/** Command-line switches for a mode. Must be applied before the app is ready. */
function applyMode(commandLine, saved) {
  const mode = saved.hardwareDecode === false ? 'software' : (saved.videoCheck && saved.videoCheck.mode) || 'auto';
  if (mode === 'software') commandLine.appendSwitch('disable-accelerated-video-decode');
  else if (mode === 'lowpower') commandLine.appendSwitch('force_low_power_gpu');
  return mode;
}

/** The graphics cards, or null when the driver doesn't answer (then nothing is tested or changed). */
function gpuInfo(app, timeout = 3000) {
  return Promise.race([app.getGPUInfo('basic').catch(() => null), new Promise((r) => setTimeout(r, timeout, null))]);
}

/** Changes whenever the result could: another card, driver, Chromium or Stashr version. */
function hardwareKey(info, versions) {
  const cards = ((info && info.gpuDevice) || []).map((d) => [d.vendorId, d.deviceId, d.driverVersion || ''].join(':')).sort();
  return [...versions, ...cards].join('|');
}

/**
 * What to do next. `result` is the clip's outcome for the mode running now, or null when not tested yet.
 * Restarts are counted: whatever a driver reports, Stashr settles on software after a few of them.
 * @returns {{ save?: object, restart?: boolean, test?: boolean }}
 */
function nextStep(saved, key, mode, result) {
  if (saved && saved.settled) return {};
  const known = saved && saved.key === key;
  if (known && saved.done) return {};
  const restarts = saved && !saved.done ? saved.restarts || 0 : 0;
  if (restarts >= MAX_RESTARTS) return { save: { key, mode: 'software', done: true, settled: true }, restart: mode !== 'software' };
  if (!known && mode !== 'auto') return { save: { key, mode: 'auto', done: false, restarts: restarts + 1 }, restart: true };
  if (result === null) return { test: true };
  if (result) return { save: { key, mode, done: true } };
  const next = MODES[MODES.indexOf(mode) + 1] || 'software';
  return { save: { key, mode: next, done: next === 'software', restarts: restarts + 1 }, restart: next !== mode };
}

/** Plays the clip in a hidden window. Only a real decoding error counts as a failure. */
async function playClip({ timeout = 6000 } = {}) {
  const w = new BrowserWindow({ show: false, width: 640, height: 360, webPreferences: { sandbox: true, contextIsolation: true, backgroundThrottling: false } });
  try {
    await w.loadFile(path.join(__dirname, '..', 'assets', 'video-check.html'));
    return await w.webContents.executeJavaScript(
      `new Promise((resolve) => {
        const v = document.querySelector('video');
        v.onended = () => resolve(true);
        v.onerror = () => resolve(v.error.code !== 3);
        setTimeout(() => resolve(true), ${Number(timeout)});
        v.muted = true;
        v.playbackRate = 2;
        v.src = 'video-check.mp4';
        v.play().catch(() => {});
      })`,
      true
    );
  } catch {
    return true;
  } finally {
    if (!w.isDestroyed()) w.destroy();
  }
}

module.exports = { applyMode, gpuInfo, hardwareKey, nextStep, playClip };
