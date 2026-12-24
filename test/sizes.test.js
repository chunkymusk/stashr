'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const engine = require('../src/main/engine');

// Many sites offer less than YouTube does; none of that may stop a lookup.
test('sizes work for sites with one ready-made file', () => {
  const s = engine.estimateSizes([{ vcodec: 'h264', acodec: 'aac', height: 720, width: 1280, filesize: 5000 }], 10);
  assert.equal(s.mp4.best.bytes, 5000);
  assert.equal(s.audio.m4a, undefined);
});

test('sizes work for sites with only sound', () => {
  const s = engine.estimateSizes([{ vcodec: 'none', acodec: 'mp3', ext: 'mp3', filesize: 900 }], 10);
  assert.equal(s.mp4.best, null);
  assert.equal(s.audio.m4a.bytes, 900);
});

test('sizes work when nothing is known, or no video is small enough', () => {
  assert.equal(engine.estimateSizes([], 0).mp4.best, null);
  const s = engine.estimateSizes([{ vcodec: 'h264', acodec: 'none', height: 2160, width: 3840, filesize: 9000 }], 10);
  assert.equal(s.mp4.best.bytes, 9000);
  assert.equal(s.mp4['720'], null);
});
