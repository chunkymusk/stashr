'use strict';
const test = require('node:test');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { tmp } = require('./helpers');
const assert = require('node:assert/strict');
const { checkForUpdate, isNewer, parseVersion, safeReleaseUrl, pickInstaller, downloadInstaller } = require('../src/main/updates');

const reply = (body, ok = true, status = 200) => async () => ({ ok, status, json: async () => body });

test('versions compare numerically', () => {
  assert.ok(isNewer('1.10.0', '1.9.9'));
  assert.ok(isNewer('v2.0.0', '1.99.99'));
  assert.equal(isNewer('1.4.0', '1.4.0'), false);
  assert.equal(isNewer('1.3.9', '1.4.0'), false);
  assert.equal(isNewer('garbage', '1.4.0'), false);
  assert.equal(parseVersion('1.4'), null);
});

test('a newer release is reported with a link to the project’s own page', async () => {
  const r = await checkForUpdate('1.4.0', { fetchImpl: reply({ tag_name: 'v1.5.0', html_url: 'https://github.com/chunkymusk/stashr/releases/tag/v1.5.0' }) });
  assert.equal(r.available, true);
  assert.equal(r.latest, '1.5.0');
  assert.match(r.url, /^https:\/\/github\.com\/chunkymusk\/stashr\//);
});

test('a link pointing anywhere else is replaced by the project’s release page', () => {
  assert.equal(safeReleaseUrl('https://evil.example/x', 'v9.9.9'), 'https://github.com/chunkymusk/stashr/releases/tag/v9.9.9');
});

test('same version, drafts and pre-releases report nothing', async () => {
  assert.equal((await checkForUpdate('1.4.0', { fetchImpl: reply({ tag_name: 'v1.4.0' }) })).available, false);
  assert.equal((await checkForUpdate('1.4.0', { fetchImpl: reply({ tag_name: 'v2.0.0', prerelease: true }) })).available, false);
  assert.equal((await checkForUpdate('1.4.0', { fetchImpl: reply({ tag_name: 'v2.0.0', draft: true }) })).available, false);
});

test('a server error is reported as an error', async () => {
  await assert.rejects(checkForUpdate('1.4.0', { fetchImpl: reply({}, false, 403) }), /403/);
});

const BASE = 'https://github.com/chunkymusk/stashr/releases/download/v9.0.0/';
const release = (bytes, over = {}) => ({
  tag_name: 'v9.0.0',
  assets: [{ name: 'Stashr-Setup-9.0.0.exe', size: bytes.length, browser_download_url: `${BASE}Stashr-Setup-9.0.0.exe`, digest: `sha256:${crypto.createHash('sha256').update(bytes).digest('hex')}`, ...over }],
});
const server = (rel, bytes) => async (url) => (String(url).startsWith(BASE) ? new Response(bytes) : { ok: true, json: async () => rel });

test('an update installer is accepted only from this project and with a fingerprint', () => {
  const b = Buffer.from('x');
  assert.ok(pickInstaller(release(b)));
  assert.equal(pickInstaller(release(b, { digest: '' })), null);
  assert.equal(pickInstaller(release(b, { browser_download_url: 'https://evil.example/Stashr-Setup-9.0.0.exe' })), null);
});

test('a verified update is saved, a tampered one is refused and deleted', async () => {
  const good = Buffer.from('installer');
  const dir = path.join(tmp('upd'), 'u');
  const file = await downloadInstaller('2.0.0', dir, () => {}, { fetchImpl: server(release(good), good) });
  assert.equal(fs.readFileSync(file, 'utf8'), 'installer');
  await assert.rejects(downloadInstaller('2.0.0', dir, () => {}, { fetchImpl: server(release(good), Buffer.from('tampered!')) }), /integrity/);
  assert.deepEqual(fs.readdirSync(dir), []);
  await assert.rejects(downloadInstaller('9.0.0', dir, () => {}, { fetchImpl: server(release(good), good) }), /latest version/);
});
