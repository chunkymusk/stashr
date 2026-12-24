'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const engine = require('../src/main/engine');

const line = (msg) => `ERROR: [youtube] abc123: ${msg}`;

test('rate limits and bot checks are told apart from ordinary failures', () => {
  assert.equal(engine.classifyError(line('HTTP Error 429: Too Many Requests')), 'ratelimit');
  assert.equal(engine.classifyError(line('Sign in to confirm you’re not a bot. Use --cookies-from-browser')), 'botcheck');
  assert.equal(engine.classifyError(line("Sign in to confirm you're not a bot")), 'botcheck');
  assert.equal(engine.classifyError(line('Video unavailable. This video has been removed by the uploader')), 'fatal');
  assert.equal(engine.classifyError(line('Something odd happened')), 'retry');
});

test('the two throttling messages give different, useful advice', () => {
  const rate = engine.humanizeError(line('HTTP Error 429: Too Many Requests'));
  const bot = engine.humanizeError(line('Sign in to confirm you’re not a bot'));
  assert.match(rate, /limiting requests/i);
  assert.match(bot, /VPN/);
  assert.match(bot, /cookies from browser/i);
  assert.notEqual(rate, bot);
});

test('sites that want a sign-in say so', () => {
  const reddit = engine.humanizeError('ERROR: [Reddit] 6rrwyj: Account authentication is required. Use --cookies-from-browser or --cookies for the authentication');
  const facebook = engine.humanizeError('ERROR: [facebook] 10153231379946729: No video found. Check if this post is accessible in your browser without being logged-in. If it is not, then use --cookies-from-browser');
  for (const m of [reddit, facebook]) assert.match(m, /signed in/);
  assert.match(engine.humanizeError('ERROR: [TikTok] 1: Your IP address is blocked from accessing this post'), /another network/);
});

test('a removed video is explained plainly', () => {
  assert.match(engine.humanizeError(line('Video unavailable. This video has been removed by the uploader')), /unavailable or was removed/);
});
