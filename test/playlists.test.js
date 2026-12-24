'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs');
const path = require('path');
const { Playlists, matches, cleanRule, toM3u } = require('../src/main/playlists');
const { tmp } = require('./helpers');

const make = () => new Playlists(path.join(tmp('pl'), 'playlists.json'));
const caseoh = { enabled: true, words: ['CaseOh'] };

test('a playlist keeps its items in order and never twice', () => {
  const pl = make();
  const p = pl.create({ name: '  CaseOh vids ' });
  assert.equal(p.name, 'CaseOh vids');
  assert.equal(pl.addItems(p.id, ['a', 'b', 'a']), 2);
  assert.equal(pl.addItems(p.id, ['b', 'c']), 1);
  assert.deepEqual(pl.get(p.id).itemIds, ['a', 'b', 'c']);
  pl.reorder(p.id, ['c', 'a', 'zzz']);
  assert.deepEqual(pl.get(p.id).itemIds, ['c', 'a', 'b'], 'unknown ids are ignored, unmentioned ones are kept');
  pl.removeItems(p.id, ['a']);
  assert.deepEqual(pl.get(p.id).itemIds, ['c', 'b']);
});

test('two playlists never share a name', () => {
  const pl = make();
  pl.create({ name: 'Music' });
  assert.equal(pl.create({ name: 'music' }).name, 'music 2');
  assert.equal(pl.create({}).name, 'New playlist');
  const m = pl.all()[0];
  assert.equal(pl.update(m.id, { name: 'Music' }).name, 'Music', 'saving without renaming keeps the name');
});

test('auto-add matches however the channel spells it', () => {
  const rule = cleanRule(caseoh);
  assert.ok(matches(rule, { uploader: 'caseoh_', title: 'x' }));
  assert.ok(matches(rule, { uploader: 'Case Oh Games', title: 'x' }));
  assert.ok(matches(rule, { uploader: 'Clips', title: 'CASEOH plays horror' }));
  assert.equal(matches(rule, { uploader: 'Someone', title: 'cooking' }), false);
  assert.equal(matches(cleanRule({ ...caseoh, where: 'channel' }), { uploader: 'Clips', title: 'CaseOh plays' }), false);
  assert.equal(matches(cleanRule({ ...caseoh, type: 'audio' }), { uploader: 'CaseOh', type: 'video' }), false);
});

test('an empty rule matches nothing, not everything', () => {
  assert.equal(cleanRule({ enabled: true, words: ['  ', '!!'] }).enabled, false);
  assert.equal(matches(cleanRule({ enabled: true, words: [] }), { title: 'anything' }), false);
});

test('finished downloads land in matching playlists once', () => {
  const pl = make();
  const p = pl.create({ name: 'CaseOh vids', rule: caseoh });
  pl.create({ name: 'Other' });
  const item = { id: 'v1', uploader: 'CaseOh', title: 'Funny' };
  assert.deepEqual(pl.autoAdd(item), ['CaseOh vids']);
  assert.deepEqual(pl.autoAdd(item), []);
  assert.deepEqual(pl.get(p.id).itemIds, ['v1']);
  assert.equal(pl.applyRule(p.id, [item, { id: 'v0', uploader: 'CASEOH', title: '' }, { id: 'n', title: 'no' }]), 1);
});

test('removing or re-downloading a video updates every playlist', () => {
  const pl = make();
  const p = pl.create({ name: 'A', itemIds: ['a', 'b', 'c'] });
  pl.replace('b', 'b2');
  assert.deepEqual(pl.get(p.id).itemIds, ['a', 'b2', 'c']);
  assert.equal(pl.forget(['a']), true);
  assert.equal(pl.forget(['nope']), false);
  assert.deepEqual(pl.get(p.id).itemIds, ['b2', 'c']);
  assert.deepEqual(pl.list((i) => i === 'c')[0].itemIds, ['c'], 'the window only sees items in the library');
});

test('bad values from the window are cleaned, and everything survives a restart', () => {
  const file = path.join(tmp('pl'), 'playlists.json');
  const pl = new Playlists(file);
  const p = pl.create({ name: 'x'.repeat(500), color: 'url(evil)', rule: 'nope' });
  assert.equal(p.name.length, 80);
  assert.equal(p.color, '');
  pl.update(p.id, { name: 'Kept', id: 'hacked', itemIds: ['hacked'] });
  pl.flush();
  const again = new Playlists(file).get(p.id);
  assert.equal(again.name, 'Kept');
  assert.deepEqual(again.itemIds, []);
  assert.ok(fs.existsSync(file));
});

test('exported playlists cannot be broken by odd titles', () => {
  const text = toM3u('Mix', [{ title: 'A\nB', uploader: 'C', duration: 61.4, filePath: '/m/a.mp3' }]);
  assert.equal(text, '#EXTM3U\n#PLAYLIST:Mix\n#EXTINF:61,C - A B\n/m/a.mp3\n');
});

// The same cases as in the Android app's CoreTest.kt.
const { isMusic } = require('../src/main/music');
test('music videos are recognised', () => {
  const yes = [
    { title: 'Artist - Song (Official Music Video)' },
    { title: 'Artist - Song [Official Video]' },
    { title: 'Song (Lyrics)' },
    { title: 'Anything', uploader: 'Artist - Topic' },
    { title: 'Song', uploader: 'ArtistVEVO' },
    { title: 'Song', url: 'https://music.youtube.com/watch?v=1' },
    { title: 'Plain name', meta: { categories: ['Music'] } },
  ];
  const no = [
    { title: 'CaseOh plays a horror game', uploader: 'CaseOh', meta: { categories: ['Gaming'] } },
    { title: 'I made a music video in 24 hours', meta: { categories: ['Entertainment'] } },
    { title: 'Game trailer (Official Video)', meta: { categories: ['Gaming'] } },
    { title: 'Cooking with music on' },
    {},
  ];
  for (const i of yes) assert.equal(isMusic(i), true, JSON.stringify(i));
  for (const i of no) assert.equal(isMusic(i), false, JSON.stringify(i));
});

test('a music playlist is made once and fills itself', () => {
  const pl = make();
  const song = { id: 's1', title: 'Song (Official Audio)' };
  pl.ensureMusic([song, { id: 'v', title: 'Vlog' }]);
  pl.ensureMusic([song]);
  assert.equal(pl.all().length, 1);
  assert.deepEqual(pl.all()[0].itemIds, ['s1']);
  assert.deepEqual(pl.autoAdd({ id: 's2', title: 'B', meta: { categories: ['Music'] } }), ['Music']);
  pl.update(pl.all()[0].id, { rule: { enabled: false, music: true } });
  assert.equal(pl.hasMusic(), false);
});
