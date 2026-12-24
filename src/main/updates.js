'use strict';
/**
 * "Is there a newer Stashr?" check, plus the download behind "Update now" on Windows.
 * Requests go to GitHub's public releases API and only this project's own files are ever accepted.
 */
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const http = require('./http');

const RELEASES_API = 'https://api.github.com/repos/chunkymusk/stashr/releases/latest';
const RELEASES_PAGE_PREFIX = 'https://github.com/chunkymusk/stashr/';

/** "v1.4.0" → [1, 4, 0]; anything that isn't a plain numeric version → null. */
function parseVersion(v) {
  const m = /^v?(\d+)\.(\d+)\.(\d+)(?:[-+].*)?$/.exec(String(v || '').trim());
  return m ? [Number(m[1]), Number(m[2]), Number(m[3])] : null;
}

/** True when `latest` is a higher version than `current`. */
function isNewer(latest, current) {
  const a = parseVersion(latest);
  const b = parseVersion(current);
  if (!a || !b) return false;
  for (let i = 0; i < 3; i++) if (a[i] !== b[i]) return a[i] > b[i];
  return false;
}

/** Only links to this project's own releases are ever offered to the user. */
function safeReleaseUrl(url, tag) {
  const u = String(url || '');
  return u.startsWith(RELEASES_PAGE_PREFIX) ? u : `${RELEASES_PAGE_PREFIX}releases/tag/${encodeURIComponent(tag)}`;
}

async function checkForUpdate(currentVersion, { fetchImpl = http.fetch, api = RELEASES_API } = {}) {
  const res = await fetchImpl(api, {
    headers: { Accept: 'application/vnd.github+json', 'User-Agent': 'Stashr-update-check' },
    signal: AbortSignal.timeout(15000),
  });
  if (!res.ok) throw new Error(`The update server answered ${res.status}.`);
  const body = await res.json();
  const tag = String(body.tag_name || '');
  if (body.draft || body.prerelease || !parseVersion(tag)) return { available: false, current: currentVersion };
  const available = isNewer(tag, currentVersion);
  return {
    available,
    current: currentVersion,
    latest: tag.replace(/^v/, ''),
    url: available ? safeReleaseUrl(body.html_url, tag) : '',
  };
}

/** The Windows installer of a release: its address must be this project's and it must list a SHA-256 fingerprint. */
function pickInstaller(release) {
  const version = String(release.tag_name || '').replace(/^v/, '');
  const asset = (release.assets || []).find((a) => a.name === `Stashr-Setup-${version}.exe`);
  if (!asset || !String(asset.browser_download_url).startsWith(`${RELEASES_PAGE_PREFIX}releases/download/`)) return null;
  const digest = /^sha256:([0-9a-f]{64})$/i.exec(String(asset.digest || ''));
  return digest ? { name: asset.name, url: asset.browser_download_url, size: asset.size, sha256: digest[1].toLowerCase() } : null;
}

/** Downloads the newest installer into `dir` and returns its path. Refuses anything that fails the check. */
async function downloadInstaller(currentVersion, dir, onProgress = () => {}, { fetchImpl = http.fetch, api = RELEASES_API } = {}) {
  const res = await fetchImpl(api, { headers: { Accept: 'application/vnd.github+json', 'User-Agent': 'Stashr-update-check' }, signal: AbortSignal.timeout(15000) });
  if (!res.ok) throw new Error(`The update server answered ${res.status}.`);
  const release = await res.json();
  if (!isNewer(release.tag_name, currentVersion)) throw new Error('You already have the latest version.');
  const asset = pickInstaller(release);
  if (!asset) throw new Error('This release has no installer that can be verified. Download it from the releases page instead.');

  fs.rmSync(dir, { recursive: true, force: true });
  fs.mkdirSync(dir, { recursive: true });
  const file = path.join(dir, asset.name);
  const dl = await fetchImpl(asset.url, { redirect: 'follow' });
  if (!dl.ok || !dl.body) throw new Error(`The update download failed (HTTP ${dl.status}).`);
  const hash = crypto.createHash('sha256');
  const out = fs.openSync(file, 'w');
  let received = 0;
  let last = 0;
  try {
    for await (const chunk of dl.body) {
      hash.update(chunk);
      fs.writeSync(out, chunk);
      received += chunk.length;
      if (Date.now() - last > 150) {
        last = Date.now();
        onProgress({ received, total: asset.size });
      }
    }
  } finally {
    fs.closeSync(out);
  }
  if (hash.digest('hex') !== asset.sha256) {
    fs.rmSync(file, { force: true });
    throw new Error('The downloaded update failed its integrity check, so it was not installed.');
  }
  return file;
}

module.exports = { downloadInstaller, pickInstaller, checkForUpdate, isNewer, parseVersion, safeReleaseUrl };
