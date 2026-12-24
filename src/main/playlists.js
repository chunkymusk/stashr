'use strict';
const crypto = require('crypto');
const { JsonStore } = require('./store');
const { isMusic } = require('./music');

const MAX_NAME = 80;
const MAX_WORDS = 20;
const COLOR = /^#[0-9a-fA-F]{6}$/;

/** Lower case, letters and digits only, so “CaseOh”, “caseoh_” and “Case Oh” all match each other. */
function squash(text) {
  return String(text || '')
    .normalize('NFKD')
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, '');
}

function cleanText(v, max) {
  // eslint-disable-next-line no-control-regex
  return String(v ?? '').replace(/[\u0000-\u001f]+/g, ' ').trim().slice(0, max);
}

/** Auto-add rule: { enabled, music: all music by itself, words: [...], where: any|channel|title, type: any|video|audio } */
function cleanRule(rule) {
  const r = rule && typeof rule === 'object' ? rule : {};
  const words = (Array.isArray(r.words) ? r.words : String(r.words || '').split(','))
    .map((w) => cleanText(w, 60))
    .filter((w) => squash(w));
  const unique = [...new Map(words.map((w) => [squash(w), w])).values()].slice(0, MAX_WORDS);
  return {
    enabled: !!r.enabled && (unique.length > 0 || !!r.music),
    music: !!r.music,
    words: unique,
    where: ['channel', 'title'].includes(r.where) ? r.where : 'any',
    type: ['video', 'audio'].includes(r.type) ? r.type : 'any',
  };
}

function matches(rule, item) {
  if (!rule || !rule.enabled || !item) return false;
  if (rule.type !== 'any' && item.type !== rule.type) return false;
  if (rule.music && isMusic(item)) return true;
  const channel = squash(`${item.uploader || ''} ${(item.meta && item.meta.channel) || ''}`);
  const title = squash(item.title);
  return rule.words.some((w) => {
    const needle = squash(w);
    return (rule.where !== 'title' && channel.includes(needle)) || (rule.where !== 'channel' && title.includes(needle));
  });
}

/**
 * Playlists made by the user. A playlist holds library item ids in order; the files themselves stay
 * where they are, so deleting a playlist never deletes a video.
 */
class Playlists {
  constructor(file) {
    this.store = new JsonStore(file, []);
  }

  all() {
    return this.store.get();
  }

  get(id) {
    return this.all().find((p) => p.id === id);
  }

  /** What the window shows: only ids that are in the library right now. */
  list(has = () => true) {
    return this.all().map((p) => ({ ...p, itemIds: p.itemIds.filter(has) }));
  }

  uniqueName(name, exceptId) {
    const base = cleanText(name, MAX_NAME) || 'New playlist';
    const taken = new Set(this.all().filter((p) => p.id !== exceptId).map((p) => p.name.toLowerCase()));
    if (!taken.has(base.toLowerCase())) return base;
    for (let n = 2; ; n++) if (!taken.has(`${base} ${n}`.toLowerCase())) return `${base} ${n}`;
  }

  create({ name, description, color, rule, itemIds } = {}) {
    const now = Date.now();
    const playlist = {
      id: crypto.randomUUID(),
      name: this.uniqueName(name),
      description: cleanText(description, 300),
      color: COLOR.test(color) ? color : '',
      rule: cleanRule(rule),
      itemIds: [...new Set((Array.isArray(itemIds) ? itemIds : []).map(String))],
      createdAt: now,
      updatedAt: now,
    };
    this.store.set([...this.all(), playlist]);
    return playlist;
  }

  change(id, fn) {
    let result = null;
    this.store.set(
      this.all().map((p) => {
        if (p.id !== id) return p;
        result = { ...p, ...fn(p), updatedAt: Date.now() };
        return result;
      })
    );
    return result;
  }

  update(id, patch) {
    const p = patch && typeof patch === 'object' ? patch : {};
    return this.change(id, () => ({
      ...('name' in p ? { name: this.uniqueName(p.name, id) } : {}),
      ...('description' in p ? { description: cleanText(p.description, 300) } : {}),
      ...('color' in p ? { color: COLOR.test(p.color) ? p.color : '' } : {}),
      ...('rule' in p ? { rule: cleanRule(p.rule) } : {}),
    }));
  }

  remove(id) {
    this.store.set(this.all().filter((p) => p.id !== id));
  }

  /** Adds items at the end, skipping ones already there. Returns how many were new. */
  addItems(id, itemIds) {
    const playlist = this.get(id);
    if (!playlist) return 0;
    const have = new Set(playlist.itemIds);
    const fresh = [...new Set((itemIds || []).map(String))].filter((i) => !have.has(i));
    if (fresh.length) this.change(id, (p) => ({ itemIds: [...p.itemIds, ...fresh] }));
    return fresh.length;
  }

  removeItems(id, itemIds) {
    const gone = new Set((itemIds || []).map(String));
    return this.change(id, (p) => ({ itemIds: p.itemIds.filter((i) => !gone.has(i)) }));
  }

  /** Saves a new order. Ids the window didn't mention (e.g. still downloading) keep their place at the end. */
  reorder(id, itemIds) {
    return this.change(id, (p) => {
      const have = new Set(p.itemIds);
      const order = [...new Set((itemIds || []).map(String))].filter((i) => have.has(i));
      const named = new Set(order);
      return { itemIds: [...order, ...p.itemIds.filter((i) => !named.has(i))] };
    });
  }

  /** An item left the library. */
  forget(itemIds) {
    const gone = new Set(itemIds.map(String));
    if (!this.all().some((p) => p.itemIds.some((i) => gone.has(i)))) return false;
    this.store.set(this.all().map((p) => ({ ...p, itemIds: p.itemIds.filter((i) => !gone.has(i)) })));
    return true;
  }

  /** The same file was downloaded again and got a new id: keep its place. */
  replace(oldId, newId) {
    if (oldId === newId) return;
    this.store.set(
      this.all().map((p) => (p.itemIds.includes(oldId) ? { ...p, itemIds: [...new Set(p.itemIds.map((i) => (i === oldId ? newId : i)))] } : p))
    );
  }

  /** Puts a finished download into every playlist whose rule matches it. Returns their names. */
  autoAdd(item) {
    return this.all()
      .filter((p) => matches(p.rule, item))
      .filter((p) => this.addItems(p.id, [item.id]) > 0)
      .map((p) => p.name);
  }

  hasMusic() {
    return this.all().some((p) => p.rule && p.rule.enabled && p.rule.music);
  }

  /** Makes the playlist that collects music, unless there is one. */
  ensureMusic(items) {
    if (this.hasMusic()) return;
    const p = this.create({ name: 'Music', color: '#ec4899', rule: { enabled: true, music: true } });
    this.applyRule(p.id, items);
  }

  /** Adds everything already in the library that matches a playlist's rule. */
  applyRule(id, items) {
    const p = this.get(id);
    if (!p) return 0;
    return this.addItems(id, items.filter((i) => matches(p.rule, i)).sort((a, b) => (a.addedAt || 0) - (b.addedAt || 0)).map((i) => i.id));
  }

  flush() {
    this.store.flush();
  }
}

/** An .m3u8 file other players (VLC, phones, car stereos) can open. */
function toM3u(name, items) {
  const line = (s) => String(s || '').replace(/[\r\n]+/g, ' ');
  return [
    '#EXTM3U',
    `#PLAYLIST:${line(name)}`,
    ...items.flatMap((i) => [`#EXTINF:${Math.round(i.duration || -1)},${line([i.uploader, i.title].filter(Boolean).join(' - '))}`, i.filePath]),
    '',
  ].join('\n');
}

module.exports = { Playlists, matches, cleanRule, toM3u };
