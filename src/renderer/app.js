(() => {
  'use strict';

  const api = window.api;
  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

  /* ================================================================
     Helpers
     ================================================================ */
  const ESC = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ESC[c]);
  const icon = (name, cls = '') =>
    `<svg class="i ${cls}" viewBox="0 0 24 24" aria-hidden="true">${window.ICONS[name] || ''}</svg>`;
  const hydrateIcons = (root = document) =>
    $$('[data-icon]', root).forEach((el) => {
      if (!el.querySelector('svg')) el.insertAdjacentHTML('afterbegin', icon(el.dataset.icon));
    });

  // Broken remote thumbnails fall back to the placeholder icon underneath
  document.addEventListener('error', (e) => e.target.tagName === 'IMG' && e.target.remove(), true);

  const isUrl = (s) => {
    try {
      const u = new URL(String(s).trim());
      return (u.protocol === 'http:' || u.protocol === 'https:') && u.hostname.includes('.');
    } catch {
      return false;
    }
  };
  /** Every link in a text, each one once. */
  const linksIn = (text) => [
    ...new Set((String(text || '').match(/https?:\/\/[^\s<>"']+/gi) || []).map((u) => u.replace(/[.,;!)\]]+$/, '')).filter(isUrl)),
  ];
  const cleanErr = (e) =>
    String((e && e.message) || e || 'Something went wrong')
      .replace(/^Error invoking remote method '[^']+':\s*/, '')
      .replace(/^Error:\s*/, '');

  function fmtBytes(n) {
    if (!n || n <= 0) return '';
    const u = ['B', 'KB', 'MB', 'GB', 'TB'];
    const i = Math.min(u.length - 1, Math.floor(Math.log(n) / Math.log(1024)));
    const v = n / 1024 ** i;
    return `${v >= 100 || i === 0 ? Math.round(v) : v.toFixed(1)} ${u[i]}`;
  }
  function fmtDuration(sec) {
    if (!sec && sec !== 0) return '';
    sec = Math.round(sec);
    const h = Math.floor(sec / 3600);
    const m = Math.floor((sec % 3600) / 60);
    const s = sec % 60;
    return h ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : `${m}:${String(s).padStart(2, '0')}`;
  }
  function fmtEta(sec) {
    if (sec == null || !isFinite(sec)) return '';
    if (sec < 60) return `${Math.max(1, Math.round(sec))}s left`;
    if (sec < 3600) return `${Math.round(sec / 60)} min left`;
    return `${(sec / 3600).toFixed(1)} h left`;
  }
  function timeAgo(ts) {
    const d = (Date.now() - ts) / 1000;
    if (d < 60) return 'just now';
    if (d < 3600) return `${Math.floor(d / 60)} min ago`;
    if (d < 86400) return `${Math.floor(d / 3600)} h ago`;
    if (d < 86400 * 7) return `${Math.floor(d / 86400)} d ago`;
    return new Date(ts).toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' });
  }
  function siteName(extractor, url) {
    const map = { Youtube: 'YouTube', YoutubeTab: 'YouTube', Vimeo: 'Vimeo', TikTok: 'TikTok', Twitter: 'X', Soundcloud: 'SoundCloud', Twitch: 'Twitch', Instagram: 'Instagram', Reddit: 'Reddit', Facebook: 'Facebook', Dailymotion: 'Dailymotion', BiliBili: 'Bilibili' };
    if (extractor) {
      const key = Object.keys(map).find((k) => extractor.toLowerCase().startsWith(k.toLowerCase()));
      if (key) return map[key];
    }
    try {
      return new URL(url).hostname.replace(/^www\.|^m\./, '');
    } catch {
      return extractor || '';
    }
  }
  function thumbHtml(src, { duration, type, fallback = 'film' } = {}) {
    const img = src
      ? `<img src="${esc(src)}" alt="" loading="lazy" referrerpolicy="no-referrer">`
      : '';
    return `<div class="thumb">${icon(fallback)}${img}${
      type ? `<span class="badge-type">${icon(type === 'audio' ? 'music' : 'film')}${type === 'audio' ? 'Audio' : 'Video'}</span>` : ''
    }${duration ? `<span class="badge-time">${fmtDuration(duration)}</span>` : ''}</div>`;
  }

  const QUALITY_LABELS = {
    best: 'Max graphics',
    1080: 'Default · 1080p',
    720: 'Fast · 720p',
  };
  const QUALITIES = ['best', '1080', '720'];
  /** "Max graphics · 4K", and what a video really has when it's below 1080p. */
  const qualityLabel = (q, max) => {
    const h = q === 'best' ? Math.min(max || 0, 2160) : Math.min(Number(q), max || Infinity);
    const name = QUALITY_LABELS[q].split(' · ')[0];
    return h ? `${name} · ${h >= 2000 ? '4K' : `${h}p`}` : QUALITY_LABELS[q];
  };
  const AUDIO_FORMATS = [['mp3', 'MP3'], ['m4a', 'M4A'], ['opus', 'Opus'], ['flac', 'FLAC'], ['wav', 'WAV']];
  const CONTAINERS = [['mp4', 'MP4'], ['mkv', 'MKV'], ['webm', 'WebM']];

  /* ================================================================
     State
     ================================================================ */
  const state = {
    settings: null,
    appInfo: null,
    view: 'download',
    info: null,
    fetching: false,
    pick: null,
    selected: new Set(),
    jobs: new Map(),
    library: [],
    lib: { q: '', filter: 'all', sort: 'newest', site: '' },
    playlists: [],
    playlistId: null,
    sel: new Set(),
    selecting: false,
    drag: null,
    batch: null, // several links being looked up
    setOpen: new Set(), // settings sections that show their extra options
    engine: null,
    engineProgress: null,
    lastClip: '',
  };

  /* ================================================================
     Toasts & menus
     ================================================================ */
  function toast(message, type = 'info', ms = 3600, action = null) {
    const el = document.createElement('div');
    el.className = `toast ${type}`;
    const ic = type === 'success' ? 'check' : type === 'error' ? 'alert' : 'info';
    el.innerHTML = `${icon(ic)}<span>${esc(message)}</span>`;
    if (action) {
      const b = document.createElement('button');
      b.className = 'toast-action';
      b.textContent = action.label;
      b.addEventListener('click', () => {
        el.remove();
        action.action();
      });
      el.appendChild(b);
    }
    $('#toasts').appendChild(el);
    setTimeout(() => {
      el.classList.add('out');
      setTimeout(() => el.remove(), 220);
    }, ms);
    return el;
  }

  function openMenu(anchor, items) {
    const menu = $('#menu');
    menu.innerHTML = items
      .map((it, i) =>
        it === '-' ? '<hr>' : `<button data-i="${i}" class="${it.danger ? 'danger' : ''}">${icon(it.icon)}<span>${esc(it.label)}</span></button>`
      )
      .join('');
    menu.hidden = false;
    const r = anchor.getBoundingClientRect();
    const mw = menu.offsetWidth;
    const mh = menu.offsetHeight;
    let left = r.right - mw;
    let top = r.bottom + 6;
    if (left < 8) left = 8;
    if (top + mh > window.innerHeight - 8) top = r.top - mh - 6;
    menu.style.left = `${left}px`;
    menu.style.top = `${top}px`;
    menu.onclick = (e) => {
      const b = e.target.closest('button[data-i]');
      if (!b) return;
      closeMenu();
      items[Number(b.dataset.i)].action();
    };
  }
  function closeMenu() {
    $('#menu').hidden = true;
  }
  document.addEventListener('mousedown', (e) => {
    if (!$('#menu').hidden && !e.target.closest('#menu')) closeMenu();
  });
  window.addEventListener('blur', closeMenu);
  window.addEventListener('resize', closeMenu);

  /* ================================================================
     Appearance
     ================================================================ */
  const darkQuery = window.matchMedia('(prefers-color-scheme: dark)');

  function contrastText(hex) {
    const m = /^#?([0-9a-f]{6})$/i.exec(hex || '');
    if (!m) return '#ffffff';
    const n = parseInt(m[1], 16);
    const [r, g, b] = [(n >> 16) & 255, (n >> 8) & 255, n & 255].map((c) => {
      c /= 255;
      return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
    });
    const L = 0.2126 * r + 0.7152 * g + 0.0722 * b;
    return L > 0.45 ? '#111216' : '#ffffff';
  }

  function applyAppearance() {
    const s = state.settings;
    const root = document.documentElement;
    const theme = s.theme === 'system' ? (darkQuery.matches ? 'dark' : 'light') : s.theme;
    root.dataset.theme = theme;
    root.dataset.density = s.density;
    root.dataset.palette = s.palette || 'stashr';
    root.dataset.corners = s.corners || 'rounded';
    root.dataset.font = s.font || 'system';
    root.classList.toggle('calm', !!s.reduceMotion);
    syncSidebar();
    $$('.pc-skip b').forEach((b) => (b.textContent = s.skipSeconds || 10));
    $('#pc-back').title = `Back ${s.skipSeconds || 10} seconds (J)`;
    $('#pc-fwd').title = `Forward ${s.skipSeconds || 10} seconds (L)`;
    root.style.setProperty('--accent', s.accent);
    root.style.setProperty('--accent-fg', contrastText(s.accent));
    if (!$('#player').hidden && !isMini()) return; // the player keeps its black title bar
    const cs = getComputedStyle(root);
    api.setTitleBarOverlay({ color: cs.getPropertyValue('--bg').trim(), symbolColor: cs.getPropertyValue('--text-2').trim() }).catch(() => {});
  }
  /** Icons only: chosen in Settings, or because the window is narrow. */
  function syncSidebar() {
    document.documentElement.classList.toggle('side-mini', state.settings?.sidebar === 'compact' || window.innerWidth <= 1000);
  }
  window.addEventListener('resize', syncSidebar);
  darkQuery.addEventListener('change', () => state.settings && applyAppearance());

  /** Saves settings. The app checks every value; a refused one is explained and the old value kept (returns null). */
  async function saveSetting(patch) {
    try {
      state.settings = await api.setSettings(patch);
    } catch (err) {
      toast(cleanErr(err), 'error', 5000);
      try {
        state.settings = await api.getSettings();
      } catch {
        /* keep what we have */
      }
      applyAppearance();
      return null;
    }
    applyAppearance();
    return state.settings;
  }

  /* ================================================================
     Navigation
     ================================================================ */
  const VIEW_TITLES = { download: 'Download', library: 'Library', music: 'Music', playlist: 'Playlist', settings: 'Settings' };
  function setView(view) {
    if (!VIEW_TITLES[view]) return;
    state.view = view;
    $$('.nav-item').forEach((b) => b.classList.toggle('active', b.dataset.view === view));
    $$('.view').forEach((v) => v.classList.toggle('active', v.id === `view-${view}`));
    $('#topbar-title').textContent = VIEW_TITLES[view];
    closeMenu();
    if (state.selecting && view !== 'library') setSelecting(false);
    if (view !== 'playlist') store.set('view', view);
    else $('#view-playlist').scrollTop = 0;
    renderSidePlaylists();
    if (view === 'playlist') renderPlaylist();
    if (view === 'library') loadLibrary();
    if (view === 'music') renderMusic();
    if (view === 'settings') renderSettings();
    if (view === 'download') checkClipboard();
  }
  $$('.nav-item').forEach((b) => b.addEventListener('click', () => setView(b.dataset.view)));

  /* ================================================================
     Engine status
     ================================================================ */
  async function refreshEngine() {
    try {
      state.engine = await api.engineStatus();
    } catch {
      state.engine = null;
    }
    renderEnginePill();
    if (state.view === 'settings') renderSettings();
  }

  function renderEnginePill() {
    const pill = $('#engine-pill');
    const text = $('.engine-text', pill);
    pill.classList.remove('ok', 'busy', 'bad');
    const p = state.engineProgress;
    if (p && p.state === 'downloading') {
      pill.classList.add('busy');
      const pct = p.total ? ` ${Math.round((p.received / p.total) * 100)}%` : '';
      text.textContent = `${state.engine && state.engine.installed ? 'Updating' : 'Installing'} engine…${pct}`;
    } else if (state.engine && state.engine.installed) {
      pill.classList.add('ok');
      text.textContent = state.engine.version ? `Engine ready · ${state.engine.version}` : 'Engine ready';
    } else {
      pill.classList.add('bad');
      text.textContent = 'Engine not installed';
    }
  }
  $('#engine-pill').addEventListener('click', () => {
    setView('settings');
    setTimeout(() => $('#settings-engine') && $('#settings-engine').scrollIntoView({ behavior: 'smooth', block: 'center' }), 50);
  });

  /* Update notice (the app only tells you; installing is a download from the releases page) */
  function updateNote() {
    const u = state.update;
    return u
      ? `Stashr ${esc(u.latest)} is available. <a href="#" id="open-release">See what’s new</a>`
      : 'Stashr checks GitHub for new versions once a day. Updating keeps your library, playlists and settings.';
  }
  function announceUpdate(info) {
    state.update = info;
    toast(`Stashr ${info.latest} is available`, 'info', 12000, { label: 'Update now', action: () => updateNow() });
    const b = $('#update-now');
    if (b) b.hidden = false;
  }

  const MAC_UPDATE = 'curl -fsSL https://raw.githubusercontent.com/chunkymusk/stashr/main/install.sh | bash';
  let updateToast = null;
  api.on('app:updateProgress', ({ received, total }) => {
    if (updateToast) $('span', updateToast).textContent = `Downloading the update… ${total ? `${Math.round((received / total) * 100)}%` : ''}`;
  });
  /** Windows installs by itself; elsewhere the user gets the one-line command or the download page. */
  async function updateNow() {
    updateToast = toast('Downloading the update…', 'info', 15 * 60000);
    try {
      const res = await api.selfUpdate();
      if (res && res.ok) {
        $('span', updateToast).textContent = 'Installing. Stashr reopens by itself in a moment.';
        return;
      }
      updateToast.remove();
      if (state.appInfo?.platform === 'darwin') {
        const yes = await confirmDialog({ title: 'Update Stashr on your Mac', text: 'Copy the update command, open Terminal, paste it and press Return. It swaps the old version for the new one and keeps your library, playlists and settings.', ok: 'Copy command' });
        if (yes) {
          await navigator.clipboard.writeText(MAC_UPDATE);
          state.lastClip = MAC_UPDATE;
          toast('Copied. Paste it in Terminal.', 'success', 5000);
        }
      } else if (state.update) api.openExternal(state.update.url);
    } catch (err) {
      updateToast.remove();
      toast(cleanErr(err), 'error', 7000);
    }
  }
  document.addEventListener('click', (e) => {
    const a = e.target.closest && e.target.closest('#open-release');
    if (!a) return;
    e.preventDefault();
    if (state.update) api.openExternal(state.update.url);
  });
  api.on('app:update', (info) => info && info.available && announceUpdate(info));

  api.on('engine:progress', async (p) => {
    state.engineProgress = p;
    if (p.state === 'done') {
      state.engineProgress = null;
      state.engine = p.status;
      if (!p.silent) toast(`Download engine ready (${p.status.version || 'latest'})`, 'success');
    } else if (p.state === 'error') {
      state.engineProgress = null;
      if (!p.silent) toast(`Engine setup failed: ${p.message}`, 'error', 6000);
    }
    renderEnginePill();
    if (state.view === 'settings') renderEngineSection();
  });

  /* ================================================================
     Download view — URL input & preview
     ================================================================ */
  const urlInput = $('#url-input');
  const fetchBtn = $('#fetch-btn');

  $('#url-form').addEventListener('submit', (e) => {
    e.preventDefault();
    fetchInfo(urlInput.value);
  });
  // A one-line box would glue pasted lines together, so several links are taken out first.
  urlInput.addEventListener('paste', (e) => {
    const links = linksIn(e.clipboardData.getData('text'));
    if (links.length < 2) return;
    e.preventDefault();
    fetchMany(links);
  });
  $('#many-links').addEventListener('click', () => linksDialog());

  $('#paste-btn').addEventListener('click', async () => {
    const text = await api.readClipboard();
    if (!text) return toast('Your clipboard is empty', 'info');
    if (linksIn(text).length > 1) return fetchMany(linksIn(text));
    urlInput.value = text;
    if (isUrl(text)) fetchInfo(text);
    else toast('The clipboard doesn’t contain a link', 'error');
  });

  /** A box for a whole list of links; they become one list to choose from. */
  function linksDialog(playlist = null) {
    const wrap = document.createElement('div');
    wrap.className = 'dialog-backdrop';
    wrap.innerHTML = `<div class="dialog links-dialog" role="dialog" aria-modal="true"><h3>${playlist ? `Add links to “${esc(playlist.name)}”` : 'Add many links'}</h3>
      <textarea class="input" rows="9" placeholder="Paste your links here, one per line.\nVideos, songs and whole playlists all work." spellcheck="false"></textarea>
      <div class="dialog-actions"><span class="links-count muted"></span><button class="btn btn-ghost" data-r="0">Cancel</button><button class="btn btn-primary" data-r="1" disabled>Load</button></div></div>`;
    document.body.appendChild(wrap);
    const box = $('textarea', wrap);
    const ok = $('[data-r="1"]', wrap);
    const count = () => {
      const n = linksIn(box.value).length;
      ok.disabled = !n;
      ok.textContent = n > 1 ? `Load ${n} links` : 'Load';
      $('.links-count', wrap).textContent = box.value.trim() && !n ? 'No links found yet' : '';
    };
    const done = (yes) => {
      wrap.remove();
      document.removeEventListener('keydown', onKey, true);
      if (!yes) return;
      setView('download');
      fetchMany(linksIn(box.value), playlist?.id);
    };
    const onKey = (e) => {
      if (e.key === 'Escape' || (e.key === 'Enter' && (e.ctrlKey || e.metaKey) && !ok.disabled)) {
        e.preventDefault();
        e.stopPropagation();
        done(e.key === 'Enter');
      }
    };
    document.addEventListener('keydown', onKey, true);
    box.addEventListener('input', count);
    wrap.addEventListener('mousedown', (e) => e.target === wrap && !box.value.trim() && done(false));
    wrap.addEventListener('click', (e) => {
      const b = e.target.closest('[data-r]');
      if (b) done(b.dataset.r === '1');
    });
    box.focus();
  }

  /** Looks up several links, a few at a time. One that fails doesn't hold up the others. */
  async function fetchMany(links, playlistId = '') {
    if (state.fetching) return toast('Still loading the last one', 'info');
    if (!links.length) return;
    hideClip();
    urlInput.value = '';
    const run = { total: links.length, done: 0, stop: false };
    state.batch = run;
    state.fetching = true;
    state.info = null;
    fetchBtn.disabled = true;
    renderPreview();
    const found = new Array(links.length).fill(null);
    const failed = [];
    let at = 0;
    const work = async () => {
      while (at < links.length && !run.stop) {
        const n = at++;
        try {
          const info = await api.fetchInfo(links[n]);
          found[n] = info.type === 'playlist' ? info.entries : [info];
        } catch (err) {
          failed.push({ url: links[n], error: cleanErr(err) });
        }
        run.done++;
        const label = $('#batch-n');
        if (label && !run.stop) label.textContent = `Loading ${run.done} of ${run.total}…`;
        const bar = $('#batch-bar');
        if (bar) bar.style.width = `${(run.done / run.total) * 100}%`;
      }
    };
    await Promise.all([work(), work(), work()]);
    const entries = [...new Map(found.filter(Boolean).flat().map((e) => [e.url, e])).values()];
    state.batch = null;
    state.fetching = false;
    fetchBtn.disabled = false;
    if (entries.length) {
      const s = state.settings;
      state.info = { type: 'playlist', batch: true, url: '', title: plural(entries.length, 'item'), uploader: '', extractor: '', thumbnail: entries.find((e) => e.thumbnail)?.thumbnail || '', entries, failed };
      state.pick = { mode: s.mode, quality: s.videoQuality, container: s.videoContainer, audioFormat: s.audioFormat, playlist: getPlaylist(playlistId) ? playlistId : '' };
      state.selected = new Set(entries.map((_, i) => i));
    } else if (failed.length) toast(failed.length === 1 ? failed[0].error : `None of the ${failed.length} links could be loaded. ${failed[0].error}`, 'error', 7000);
    renderPreview();
  }

  async function fetchInfo(raw) {
    const url = String(raw || '').trim();
    if (!url) return urlInput.focus();
    if (linksIn(url).length > 1) return fetchMany(linksIn(url));
    if (!isUrl(url)) return toast('That doesn’t look like a valid link', 'error');
    hideClip();
    state.fetching = true;
    state.info = null;
    fetchBtn.disabled = true;
    fetchBtn.classList.add('loading');
    renderPreview();
    try {
      const info = await api.fetchInfo(url);
      state.info = info;
      const s = state.settings;
      state.pick = {
        mode: info.type === 'video' && !info.hasVideo ? 'audio' : s.mode,
        quality: s.videoQuality,
        container: s.videoContainer,
        audioFormat: s.audioFormat,
        // Downloading from inside a playlist's page context keeps adding to it
        playlist: '',
      };
      if (info.type === 'playlist') state.selected = new Set(info.entries.map((_, i) => i));
    } catch (err) {
      toast(cleanErr(err), 'error', 6000);
    } finally {
      state.fetching = false;
      fetchBtn.disabled = false;
      fetchBtn.classList.remove('loading');
      renderPreview();
    }
  }

  function optionsHtml() {
    const p = state.pick;
    const info = state.info;
    // Sizes come from the same format rules the download uses; "~" marks the ones that are worked out
    // (converted audio, or sites that don't publish exact sizes).
    const sizeText = (s) => (s && s.bytes ? ` — ${s.exact ? '' : '~'}${fmtBytes(s.bytes)}` : '');
    const videoSizes = (info.sizes && info.sizes[p.container === 'mp4' ? 'mp4' : 'other']) || {};
    const audioSizes = (info.sizes && info.sizes.audio) || {};
    const sizeFor = (key) => sizeText(videoSizes[key]);
    const canVideo = info.type === 'playlist' || info.hasVideo;
    return `
      <div class="field">
        <label>Format</label>
        <div class="segmented" data-pick="mode">
          <button type="button" data-value="video" class="${p.mode === 'video' ? 'active' : ''}" ${canVideo ? '' : 'disabled'}>${icon('film')}Video</button>
          <button type="button" data-value="audio" class="${p.mode === 'audio' ? 'active' : ''}">${icon('music')}Audio</button>
        </div>
      </div>
      ${
        p.mode === 'video'
          ? `<div class="field"><label>Quality</label><div class="select-wrap"><select data-pick="quality">
              ${QUALITIES.map((q) => `<option value="${q}" ${q === p.quality ? 'selected' : ''}>${qualityLabel(q, info.maxHeight)}${sizeFor(q)}</option>`)
                .join('')}
            </select></div></div>
            <div class="field"><label>Container</label><div class="select-wrap"><select data-pick="container">
              ${CONTAINERS.map(([v, l]) => `<option value="${v}" ${v === p.container ? 'selected' : ''}>${l}</option>`).join('')}
            </select></div></div>`
          : `<div class="field"><label>Audio format</label><div class="select-wrap"><select data-pick="audioFormat">
              ${AUDIO_FORMATS.map(([v, l]) => `<option value="${v}" ${v === p.audioFormat ? 'selected' : ''}>${l}${sizeText(audioSizes[v])}</option>`).join('')}
            </select></div></div>`
      }
      <div class="field"><label>Add to playlist</label><div class="select-wrap"><select data-pick="playlist">
        <option value="">None</option>
        ${info.type === 'playlist' && !info.batch ? `<option value="new:web" ${p.playlist === 'new:web' ? 'selected' : ''}>New: ${esc(String(info.title || 'Playlist').slice(0, 40))}</option>` : ''}
        <option value="new" ${p.playlist === 'new' ? 'selected' : ''}>New playlist…</option>
        ${state.playlists.map((l) => `<option value="${esc(l.id)}" ${p.playlist === l.id ? 'selected' : ''}>${esc(l.name)}</option>`).join('')}
      </select></div></div>`;
  }

  function renderPreview() {
    const root = $('#preview');
    if (state.batch) {
      root.innerHTML = `<div class="preview batch"><div class="batch-row"><b id="batch-n">Loading ${state.batch.done} of ${state.batch.total}…</b><button class="btn btn-sm btn-ghost" id="batch-stop">Stop</button></div><div class="progress"><div id="batch-bar"></div></div></div>`;
      $('#batch-stop').addEventListener('click', (e) => {
        state.batch.stop = true; // what was found so far is kept
        e.target.disabled = true;
        $('#batch-n').textContent = 'Finishing up…';
      });
      return;
    }
    if (state.fetching) {
      root.innerHTML = `
        <div class="preview preview-skeleton">
          <div class="preview-main">
            <div class="thumb"></div>
            <div class="preview-body" style="gap:10px">
              <div class="sk" style="width:85%;height:18px"></div>
              <div class="sk" style="width:55%;height:18px"></div>
              <div class="sk" style="width:35%;margin-top:6px"></div>
              <div style="flex:1"></div>
              <div style="display:flex;gap:10px"><div class="sk" style="width:150px;height:36px"></div><div class="sk" style="width:150px;height:36px"></div></div>
            </div>
          </div>
        </div>`;
      return;
    }
    const info = state.info;
    if (!info) {
      root.innerHTML = '';
      return;
    }

    const site = siteName(info.extractor, info.url);
    if (info.type === 'video') {
      root.innerHTML = `
        <div class="preview">
          <button class="icon-btn preview-x" id="preview-close" title="Clear">${icon('x')}</button>
          <div class="preview-main">
            ${thumbHtml(info.thumbnail, { duration: info.duration })}
            <div class="preview-body">
              <div class="preview-title" title="${esc(info.title)}">${esc(info.title)}</div>
              <div class="meta">
                ${site ? `<span class="site-tag">${esc(site)}</span>` : ''}
                ${info.uploader ? `<span>${esc(info.uploader)}</span>` : ''}
                ${info.maxHeight ? `<span class="sep"></span><span>Up to ${info.maxHeight}p</span>` : ''}
              </div>
              <div class="options">${optionsHtml()}
                <button class="btn btn-primary btn-lg" id="download-btn">${icon('download')}Download</button>
              </div>
            </div>
          </div>
          ${info.isLive ? `<div class="notice">${icon('alert')}This is a live stream — it will record until the stream ends or you cancel.</div>` : ''}
        </div>`;
    } else {
      const n = state.selected.size;
      root.innerHTML = `
        <div class="preview">
          <button class="icon-btn preview-x" id="preview-close" title="Clear">${icon('x')}</button>
          <div class="preview-main">
            ${thumbHtml(info.thumbnail, { fallback: 'listMusic' })}
            <div class="preview-body">
              <div class="preview-title">${esc(info.title)}</div>
              <div class="meta">
                ${site ? `<span class="site-tag">${esc(site)}</span>` : ''}
                ${info.uploader ? `<span>${esc(info.uploader)}</span><span class="sep"></span>` : ''}
                <span>${info.batch ? 'From your links' : `${info.entries.length} items`}</span>
              </div>
              <div class="options">${optionsHtml()}
                <button class="btn btn-primary btn-lg" id="download-btn" ${n ? '' : 'disabled'}>${icon('download')}Download ${n}</button>
              </div>
            </div>
          </div>
          ${info.failed?.length ? `<div class="notice batch-failed">${icon('alert')}<div><b>${plural(info.failed.length, 'link')} couldn’t be loaded</b>${info.failed.slice(0, 5).map((f) => `<p title="${esc(f.url)}">${esc(f.url.replace(/^https?:\/\/(www\.)?/, '').slice(0, 60))}: ${esc(f.error)}</p>`).join('')}${info.failed.length > 5 ? `<p>and ${info.failed.length - 5} more</p>` : ''}</div></div>` : ''}
          <div class="pl-head">
            <label><input type="checkbox" class="checkbox" id="pl-all" ${n === info.entries.length ? 'checked' : ''}> Select all</label>
            <span>${n} of ${info.entries.length} selected</span>
          </div>
          <div class="pl-list">
            ${info.entries
              .map(
                (e, i) => `
              <label class="pl-item">
                <input type="checkbox" class="checkbox" data-idx="${i}" ${state.selected.has(i) ? 'checked' : ''}>
                <span class="pl-idx">${i + 1}</span>
                <span class="pl-thumb">${e.thumbnail ? `<img src="${esc(e.thumbnail)}" alt="" loading="lazy" referrerpolicy="no-referrer">` : ''}</span>
                <span class="pl-title" title="${esc(e.title)}">${esc(e.title)}</span>
                <span class="pl-dur">${fmtDuration(e.duration)}</span>
              </label>`
              )
              .join('')}
          </div>
        </div>`;
    }
    bindPreview(root);
  }

  function bindPreview(root) {
    $$('[data-pick="mode"] button', root).forEach((b) =>
      b.addEventListener('click', () => {
        state.pick.mode = b.dataset.value;
        renderPreview();
      })
    );
    $$('select[data-pick]', root).forEach((sel) =>
      sel.addEventListener('change', () => {
        state.pick[sel.dataset.pick] = sel.value;
        // The sizes shown depend on the container (MP4 uses AAC audio, MKV/WebM use Opus)
        if (sel.dataset.pick === 'container') renderPreview();
        if (sel.dataset.pick === 'playlist' && sel.value === 'new') {
          state.pick.playlist = '';
          newPlaylist({ open: false }).then((p) => {
            if (!state.info) return;
            state.pick.playlist = p ? p.id : '';
            renderPreview();
          });
        }
      })
    );
    $('#preview-close', root).addEventListener('click', () => {
      state.info = null;
      renderPreview();
      urlInput.focus();
    });
    $('#download-btn', root).addEventListener('click', startDownload);

    const all = $('#pl-all', root);
    if (all) {
      all.addEventListener('change', () => {
        state.selected = all.checked ? new Set(state.info.entries.map((_, i) => i)) : new Set();
        renderPreview();
      });
      $$('input[data-idx]', root).forEach((cb) =>
        cb.addEventListener('change', () => {
          const i = Number(cb.dataset.idx);
          if (cb.checked) state.selected.add(i);
          else state.selected.delete(i);
          const n = state.selected.size;
          $('#download-btn', root).innerHTML = `${icon('download')}Download ${n}`;
          $('#download-btn', root).disabled = !n;
          all.checked = n === state.info.entries.length;
          $('.pl-head span', root).textContent = `${n} of ${state.info.entries.length} selected`;
        })
      );
    }
  }

  async function startDownload() {
    const info = state.info;
    if (!info) return;
    const items =
      info.type === 'video'
        ? [{ url: info.url, title: info.title, thumbnail: info.thumbnail, uploader: info.uploader, duration: info.duration, extractor: info.extractor }]
        : info.entries.filter((_, i) => state.selected.has(i));
    if (!items.length) return;
    try {
      const { playlist, ...pick } = state.pick;
      const playlistId = playlist === 'new:web' ? (await api.createPlaylist({ name: info.title })).id : playlist;
      await api.addDownloads(items, playlistId ? { ...pick, playlistId } : pick);
      toast(items.length > 1 ? `Added ${items.length} items to downloads` : 'Download started', 'success', 2200);
      state.info = null;
      urlInput.value = '';
      renderPreview();
      urlInput.focus();
    } catch (err) {
      toast(cleanErr(err), 'error');
    }
  }

  /* ---------------- Clipboard detection ---------------- */
  async function checkClipboard() {
    if (!state.settings || !state.settings.clipboardWatch || state.view !== 'download') return;
    let text = '';
    try {
      text = await api.readClipboard();
    } catch {
      return;
    }
    if (!(isUrl(text) || linksIn(text).length > 1) || text === state.lastClip || text === urlInput.value.trim() || state.fetching) return;
    state.lastClip = text;
    const many = linksIn(text).length;
    $('#clip-url').textContent = many > 1 ? `${many} links` : text;
    $('#clip-chip').hidden = false;
  }
  function hideClip() {
    $('#clip-chip').hidden = true;
  }
  $('#clip-use').addEventListener('click', () => {
    if (linksIn(state.lastClip).length < 2) urlInput.value = state.lastClip;
    fetchInfo(state.lastClip);
  });
  $('#clip-dismiss').addEventListener('click', hideClip);
  window.addEventListener('focus', checkClipboard);

  /* ---------------- Drag & drop links ---------------- */
  let dragDepth = 0;
  window.addEventListener('dragenter', (e) => {
    e.preventDefault();
    if (state.drag) return;
    dragDepth++;
    $('#drop-overlay').hidden = false;
  });
  window.addEventListener('dragleave', () => {
    if (state.drag) return;
    dragDepth = Math.max(0, dragDepth - 1);
    if (!dragDepth) $('#drop-overlay').hidden = true;
  });
  window.addEventListener('dragover', (e) => e.preventDefault());
  window.addEventListener('drop', (e) => {
    e.preventDefault();
    if (state.drag) return;
    dragDepth = 0;
    $('#drop-overlay').hidden = true;
    const many = linksIn(e.dataTransfer.getData('text/plain'));
    if (many.length > 1) {
      setView('download');
      return fetchMany(many);
    }
    const text = (e.dataTransfer.getData('text/uri-list') || e.dataTransfer.getData('text/plain') || '').split(/\r?\n/)[0].trim();
    if (isUrl(text)) {
      setView('download');
      urlInput.value = text;
      fetchInfo(text);
    } else {
      toast('Drop a link from your browser’s address bar', 'info');
    }
  });

  /* ================================================================
     Download queue
     ================================================================ */
  const STATUS = {
    queued: ['Queued', 'inbox'],
    starting: ['Starting', 'refresh'],
    downloading: ['Downloading', 'download'],
    processing: ['Processing', 'wand'],
    done: ['Completed', 'check'],
    error: ['Failed', 'alert'],
    canceled: ['Canceled', 'x'],
  };

  function jobMeta(job) {
    const [label, ic] = STATUS[job.status] || ['', 'info'];
    const fmt = job.mode === 'audio' ? (job.audioFormat || '').toUpperCase() : `${job.quality === 'best' ? 'Max' : `${job.quality}p`} ${(job.container || '').toUpperCase()}`;
    const parts = [`<span class="status">${icon(ic, job.status === 'starting' ? 'spin' : '')}${label}${
      job.status === 'downloading' ? ` ${Math.round(job.progress * 100)}%` : ''
    }</span>`];
    if (job.status === 'downloading') {
      if (job.total) parts.push(`<span>${fmtBytes(job.downloaded || 0)} of ${fmtBytes(job.total)}</span>`);
      if (job.speed) parts.push(`<span>${fmtBytes(job.speed)}/s</span>`);
      if (job.eta != null) parts.push(`<span>${fmtEta(job.eta)}</span>`);
    } else if (job.status === 'done') {
      if (job.total) parts.push(`<span>${fmtBytes(job.total)}</span>`);
    }
    parts.push(`<span>${esc(fmt)}</span>`);
    return parts.join('<span class="sep"></span>');
  }

  function jobActions(job) {
    const b = (act, ic, title, cls = '') => `<button class="icon-btn ${cls}" data-act="${act}" title="${title}">${icon(ic)}</button>`;
    switch (job.status) {
      case 'queued':
      case 'starting':
      case 'downloading':
      case 'processing':
        return b('cancel', 'x', 'Cancel', 'danger');
      case 'done':
        return b('open', 'play', 'Play') + b('reveal', 'folder', 'Show in folder') + b('remove', 'x', 'Remove from list');
      default:
        return b('retry', 'refresh', 'Retry') + b('remove', 'x', 'Remove from list');
    }
  }

  function renderJob(job) {
    state.jobs.set(job.id, job);
    const list = $('#queue-list');
    let el = list.querySelector(`[data-id="${CSS.escape(job.id)}"]`);
    if (!el) {
      el = document.createElement('div');
      el.className = 'job';
      el.dataset.id = job.id;
      el.innerHTML = `
        ${thumbHtml(job.thumbnail, { fallback: job.mode === 'audio' ? 'music' : 'film' })}
        <div class="job-body">
          <div class="job-title"></div>
          <div class="job-meta"></div>
          <div class="job-note" hidden></div>
          <div class="job-error" hidden><span class="job-error-text"></span><span class="job-error-actions"></span></div>
          <div class="progress"><div></div></div>
        </div>
        <div class="job-actions"></div>`;
      el.querySelector('.job-error-actions').addEventListener('click', (e) => {
        const btn = e.target.closest('[data-act]');
        if (btn) onJobAction(job.id, btn.dataset.act);
      });
      el.querySelector('.job-actions').addEventListener('click', (e) => {
        const btn = e.target.closest('[data-act]');
        if (btn) onJobAction(job.id, btn.dataset.act);
      });
      el.querySelector('.thumb').addEventListener('click', () => {
        if (state.jobs.get(job.id)?.status === 'done') playDownload(job.id);
      });
      list.prepend(el);
    }
    const prevStatus = el.dataset.status;
    el.dataset.status = job.status;
    const title = $('.job-title', el);
    title.textContent = job.title;
    title.title = job.title;
    $('.job-meta', el).innerHTML = jobMeta(job);
    const err = $('.job-error', el);
    err.hidden = job.status !== 'error';
    $('.job-error-text', el).textContent = job.error || '';
    err.title = job.details || job.error || '';
    if (job.status === 'error' && prevStatus !== 'error') {
      $('.job-error-actions', el).innerHTML =
        (job.fix === 'folder' ? '<button class="link-btn" data-act="folder">Choose folder</button>' : '') +
        (job.details ? '<button class="link-btn" data-act="copy">Copy details</button>' : '');
    }
    const note = $('.job-note', el);
    note.hidden = !job.note || job.status === 'error';
    note.textContent = job.note || '';
    $('.progress > div', el).style.width = `${Math.round((job.progress || 0) * 100)}%`;
    if (prevStatus !== job.status) $('.job-actions', el).innerHTML = jobActions(job);
    el.classList.toggle('is-done', job.status === 'done');
    updateQueueChrome();
  }

  // Finished downloads play in Stashr's own player (the library entry shares the job's id).
  async function playDownload(id) {
    let item = state.library.find((i) => i.id === id);
    if (!item) {
      state.library = await api.listLibrary();
      item = state.library.find((i) => i.id === id);
    }
    if (item && !item.missing) openPlayer(item);
    else toast('That file is no longer in your library', 'error');
  }
  api.on('app:play', (id) => playDownload(id));

  async function onJobAction(id, act) {
    try {
      if (act === 'cancel') await api.cancelDownload(id);
      else if (act === 'retry') await api.retryDownload(id);
      else if (act === 'remove') await api.removeDownload(id);
      else if (act === 'open') await playDownload(id);
      else if (act === 'reveal') await api.revealDownload(id);
      else if (act === 'copy') {
        const j = state.jobs.get(id);
        await navigator.clipboard.writeText(`${j?.error || ''}\n\n${j?.details || ''}\n\nLink: ${j?.url || ''}`);
        toast('Error details copied', 'success', 1800);
      } else if (act === 'folder') {
        const dir = await api.chooseFolder(state.settings.downloadDir);
        if (dir) {
          await saveSetting({ downloadDir: dir });
          await api.retryDownload(id);
        }
      }
    } catch (err) {
      toast(cleanErr(err), 'error');
    }
  }

  function updateQueueChrome() {
    const jobs = [...state.jobs.values()];
    const active = jobs.filter((j) => ['queued', 'starting', 'downloading', 'processing'].includes(j.status)).length;
    const finished = jobs.length - active;
    $('#queue-empty').hidden = jobs.length > 0;
    $('#clear-finished-btn').hidden = finished === 0;
    $('#queue-count').textContent = jobs.length ? (active ? `${active} active` : `${jobs.length}`) : '';
    const badge = $('#badge-active');
    badge.hidden = active === 0;
    badge.textContent = active;
  }

  api.on('downloads:update', (job) => {
    const prev = state.jobs.get(job.id);
    renderJob(job);
    if (job.status === 'done' && prev && prev.status !== 'done') {
      toast(`Saved “${job.title}”`, 'success');
    } else if (job.status === 'error' && prev && prev.status !== 'error') {
      toast(`Failed: ${job.error}`, 'error', 6000);
    }
  });
  api.on('downloads:removed', (id) => {
    state.jobs.delete(id);
    const el = $(`#queue-list [data-id="${CSS.escape(id)}"]`);
    if (el) el.remove();
    updateQueueChrome();
  });
  $('#clear-finished-btn').addEventListener('click', () => api.clearFinished());
  $('#open-folder-btn').addEventListener('click', () => api.openFolder());

  /* ================================================================
     Library
     ================================================================ */
  async function loadLibrary() {
    try {
      state.library = await api.listLibrary();
    } catch (err) {
      state.library = [];
      toast(cleanErr(err), 'error');
    }
    $('#badge-library').textContent = state.library.length || '';
    $('#badge-music').textContent = state.library.filter(isSong).length || '';
    if (state.view === 'library') renderLibrary();
    if (state.view === 'music') renderMusic();
    renderSidePlaylists();
    if (state.view === 'playlist') renderPlaylist();
  }
  api.on('library:changed', loadLibrary);

  const siteOf = (i) => siteName(i.extractor, i.url) || 'Your files';
  /** The site filter is only there when the library has more than one site. */
  function renderSites() {
    const count = new Map();
    for (const i of state.library) count.set(siteOf(i), (count.get(siteOf(i)) || 0) + 1);
    if (!count.has(state.lib.site)) state.lib.site = '';
    $('#lib-site-wrap').hidden = count.size < 2;
    $('#view-library .toolbar').classList.toggle('has-sites', count.size > 1);
    $('#lib-site').innerHTML = `<option value="">All sites</option>${[...count].sort((a, b) => b[1] - a[1]).map(([s]) => `<option value="${esc(s)}" ${s === state.lib.site ? 'selected' : ''}>${esc(s)}</option>`).join('')}`;
  }

  function filteredLibrary() {
    const { q, filter, sort, site } = state.lib;
    const needle = q.trim().toLowerCase();
    let items = state.library.filter((i) => (site && siteOf(i) !== site ? false :
      filter === 'all' ? true : filter === 'favorites' ? i.favorite : filter === 'unwatched' ? !i.watched : i.type === filter
    ));
    if (needle) {
      items = items.filter((i) =>
        [i.title, i.uploader, siteName(i.extractor, i.url), i.ext].some((v) => String(v || '').toLowerCase().includes(needle))
      );
    }
    const by = {
      newest: (a, b) => b.addedAt - a.addedAt,
      oldest: (a, b) => a.addedAt - b.addedAt,
      title: (a, b) => a.title.localeCompare(b.title),
      size: (a, b) => (b.size || 0) - (a.size || 0),
      duration: (a, b) => (b.duration || 0) - (a.duration || 0),
      channel: (a, b) => (a.uploader || '~').localeCompare(b.uploader || '~') || a.title.localeCompare(b.title),
      recent: (a, b) => (b.lastPlayedAt || 0) - (a.lastPlayedAt || 0) || b.addedAt - a.addedAt,
    }[sort] || ((a, b) => b.addedAt - a.addedAt);
    return items.sort(by);
  }

  function resBadge(i) {
    const h = i.tech?.height || (i.type === 'video' && /^\d+$/.test(String(i.quality)) ? Number(i.quality) : 0);
    if (!h || i.type === 'audio' || state.settings.showBadges === false) return '';
    const label = h >= 2000 ? '4K' : h >= 1400 ? '1440p' : h >= 1000 ? '1080p' : h >= 700 ? '720p' : '';
    return label ? `<span class="badge-res">${label}</span>` : '';
  }
  const isNew = (i) => !i.lastPlayedAt && !i.watched && !i.position && Date.now() - i.addedAt < 3 * 86400000;

  function continueRow() {
    const { q, filter, site } = state.lib;
    if (state.settings.showContinue === false || state.selecting) return '';
    if (q.trim() || site || (filter !== 'all' && filter !== 'video')) return '';
    const items = state.library
      .filter((i) => !i.missing && !i.watched && i.position > 5 && i.duration && i.position < i.duration - 10 && (filter === 'all' || i.type === filter))
      .sort((a, b) => (b.lastPlayedAt || 0) - (a.lastPlayedAt || 0))
      .slice(0, 8);
    if (!items.length) return '';
    return `<section class="continue"><div class="continue-head"><h2>Continue watching</h2><span>${items.length} in progress</span></div>
      <div class="continue-row">${items
        .map((i) => {
          const pct = Math.min(100, Math.round((i.position / i.duration) * 100));
          const left = Math.max(0, i.duration - i.position);
          return `<button class="cw" data-id="${esc(i.id)}" data-play title="${esc(i.title)}">${icon(i.type === 'audio' ? 'music' : 'film')}${
            i.thumbUrl ? `<img src="${esc(i.thumbUrl)}" alt="" loading="lazy">` : ''
          }<div class="cw-body"><span class="cw-play">${icon('play')}</span><div class="cw-text"><div class="cw-title">${esc(i.title)}</div><div class="cw-sub">${fmtDuration(left)} left${
            i.uploader ? ` · ${esc(i.uploader)}` : ''
          }</div></div></div><div class="cw-bar"><div style="width:${pct}%"></div></div></button>`;
        })
        .join('')}</div></section>`;
  }

  function watchOverlay(i) {
    const badges = state.settings.showBadges !== false;
    if (badges && isNew(i)) return '<span class="badge-new">NEW</span>';
    if (badges && i.watched) return `<span class="badge-watched">${icon('check')}Watched</span>`;
    if (i.position > 5 && i.duration) {
      return `<div class="watch-bar"><div style="width:${Math.min(100, Math.round((i.position / i.duration) * 100))}%"></div></div>`;
    }
    return '';
  }

  function renderLibrary() {
    renderSites();
    const all = state.library;
    const items = filteredLibrary();
    state.visible = items;
    const totalSize = all.reduce((s, i) => s + (i.missing ? 0 : i.size || 0), 0);
    const missing = all.filter((i) => i.missing).length;
    const favs = all.filter((i) => i.favorite).length;
    $('#library-stats').innerHTML = all.length
      ? `${all.length} item${all.length === 1 ? '' : 's'} · ${fmtBytes(totalSize) || '0 B'}${favs ? ` · ${favs} favorite${favs === 1 ? '' : 's'}` : ''}${
          missing ? ` · <a href="#" id="clean-missing" style="color:var(--warning)">${missing} missing — clean up</a>` : ''
        }`
      : 'Everything you’ve downloaded, playable offline.';
    const cm = $('#clean-missing');
    if (cm)
      cm.addEventListener('click', async (e) => {
        e.preventDefault();
        await api.removeMissing();
        toast('Removed missing files from the library', 'success');
      });

    const s = state.settings;
    $$('#lib-view button').forEach((b) => b.classList.toggle('active', b.dataset.value === s.libraryView));
    $$('#lib-size button').forEach((b) => b.classList.toggle('active', b.dataset.value === s.cardSize));
    $('#lib-size').hidden = s.libraryView !== 'grid';
    $$('#lib-filter button').forEach((b) => b.classList.toggle('active', b.dataset.value === state.lib.filter));

    const root = $('#library-items');
    const empty = $('#library-empty');
    if (!items.length) {
      root.innerHTML = '';
      empty.hidden = false;
      const fav = state.lib.filter === 'favorites';
      syncSelection();
      $('#library-empty-title').textContent = all.length ? (fav ? 'No favorites yet' : 'No matches') : 'Your library is empty';
      $('#library-empty-text').textContent = all.length
        ? fav ? 'Tap the star on any video to keep it here.' : 'Try a different search or filter.'
        : 'Finished downloads show up here. Already have videos in your folder? Use Scan folder.';
      return;
    }
    empty.hidden = true;

    const thumbOpts = (i) => ({ fallback: i.type === 'audio' ? 'music' : 'film' });
    if (s.libraryView === 'list') {
      root.innerHTML = `${continueRow()}<div class="lib-list">${items
        .map(
          (i) => `
        <div class="row ${i.missing ? 'missing' : ''}" data-id="${esc(i.id)}" draggable="true">
          <div style="position:relative" data-play>${thumbHtml(i.thumbUrl, thumbOpts(i))}<span class="sel-box">${icon('check')}</span></div>
          <div style="min-width:0">
            <div class="row-title" title="${esc(i.title)}">${i.favorite ? `<span class="fav-mark">${icon('star')}</span>` : ''}${esc(i.title)}</div>
            <div class="row-sub">${i.missing ? '<span class="missing-tag">File missing</span> · ' : ''}${esc(
              [i.uploader, siteName(i.extractor, i.url), i.watched ? 'Watched' : ''].filter(Boolean).join(' · ')
            )}</div>
          </div>
          <div class="row-cell ext">${esc(i.ext)}</div>
          <div class="row-cell hide-sm">${fmtDuration(i.duration)}</div>
          <div class="row-cell hide-sm">${fmtBytes(i.size)}</div>
          <button class="icon-btn" data-more title="More">${icon('more')}</button>
        </div>`
        )
        .join('')}</div>`;
    } else {
      root.innerHTML = `${continueRow()}<div class="lib-grid size-${esc(s.cardSize)}">${items
        .map(
          (i) => `
        <div class="card ${i.missing ? 'missing' : ''}" data-id="${esc(i.id)}" draggable="true">
          <div style="position:relative">
            ${thumbHtml(i.thumbUrl, { ...thumbOpts(i), duration: i.duration, type: i.type === 'audio' ? 'audio' : '' })}
            ${watchOverlay(i)}
            ${resBadge(i)}
            ${i.missing ? '' : `<button class="play" data-play title="Play"><span>${icon('play')}</span></button>`}
            <button class="fav ${i.favorite ? 'on' : ''}" data-fav title="${i.favorite ? 'Remove from favorites' : 'Add to favorites'}">${icon('star')}</button>
            <span class="sel-box">${icon('check')}</span>
          </div>
          <div class="card-body">
            <div class="card-text">
              <div class="card-title" title="${esc(i.title)}">${esc(i.title)}</div>
              <div class="card-sub">${
                s.showDetails === false && !i.missing ? esc(i.uploader || '') : i.missing ? '<span class="missing-tag">File missing</span>' : esc([i.uploader || siteName(i.extractor, i.url), fmtBytes(i.size), timeAgo(i.addedAt)].filter(Boolean).join(' · '))
              }</div>
            </div>
            <button class="icon-btn sm" data-more title="More">${icon('more')}</button>
          </div>
        </div>`
        )
        .join('')}</div>`;
    }
    syncSelection();
  }

  function findItem(el) {
    const host = el.closest('[data-id]');
    return host && state.library.find((i) => i.id === host.dataset.id);
  }

  async function toggleFavorite(item) {
    item.favorite = !item.favorite;
    await api.updateItem(item.id, { favorite: item.favorite });
    if (player.item && player.item.id === item.id) for (const f of ['#player-fav', '#pm-fav']) $(f).classList.toggle('on', item.favorite);
  }

  /** Plays an item; what follows it is the list it was picked from. */
  function playItem(item, list = state.visible) {
    if (!item || item.missing) return;
    const from = list && list.some((i) => i.id === item.id) ? list : state.library;
    openPlayer(item, { queue: { ids: from.filter((i) => !i.missing).map((i) => i.id), label: 'Library' } });
  }

  $('#library-items').addEventListener('click', (e) => {
    const item = findItem(e.target);
    if (!item) return;
    if ((state.selecting || e.ctrlKey || e.metaKey) && !e.target.closest('.cw')) return toggleSelected(item.id);
    if (e.target.closest('[data-fav]')) return toggleFavorite(item);
    if (e.target.closest('[data-play]')) return playItem(item);
    const more = e.target.closest('[data-more]');
    if (more) libraryMenu(more, item);
  });
  $('#library-items').addEventListener('dblclick', (e) => {
    const item = findItem(e.target);
    if (item && !state.selecting && !e.target.closest('button')) playItem(item);
  });
  $('#library-items').addEventListener('contextmenu', (e) => {
    const item = findItem(e.target);
    if (!item) return;
    e.preventDefault();
    libraryMenu(pointAnchor(e), item);
  });

  function libraryMenu(anchor, item) {
    const items = [];
    if (!item.missing) {
      items.push({ label: 'Play', icon: 'play', action: () => playItem(item) });
      if (player.item && player.item.id !== item.id) {
        items.push({ label: 'Play next', icon: 'skipForward', action: () => playNext(item) });
        items.push({ label: 'Add to queue', icon: 'queue', action: () => addToQueue([item]) });
      }
      items.push({ label: 'Details', icon: 'info', action: () => openPlayer(item, { details: true }) });
      items.push({ label: 'Show in folder', icon: 'folder', action: () => api.revealItem(item.id) });
      items.push('-');
    }
    items.push({ label: 'Add to playlist…', icon: 'listPlus', action: () => addToMenu(anchor, [item.id]) });
    items.push({ label: item.favorite ? 'Remove from favorites' : 'Add to favorites', icon: 'star', action: () => toggleFavorite(item) });
    items.push({
      label: item.watched ? 'Mark as unwatched' : 'Mark as watched',
      icon: item.watched ? 'eyeOff' : 'eye',
      action: () => api.updateItem(item.id, { watched: !item.watched, position: 0 }),
    });
    items.push({
      label: 'Rename',
      icon: 'edit',
      action: async () => {
        const title = await askText('Rename', item.title);
        if (title && title !== item.title) await api.updateItem(item.id, { title });
      },
    });
    if (item.url) {
      items.push('-');
      items.push({
        label: 'Copy link',
        icon: 'copy',
        action: async () => {
          await navigator.clipboard.writeText(item.url);
          state.lastClip = item.url;
          toast('Link copied', 'success', 1800);
        },
      });
      items.push({ label: 'Open original page', icon: 'globe', action: () => api.openExternal(item.url) });
      items.push({
        label: 'Download again',
        icon: 'refresh',
        action: () => {
          setView('download');
          urlInput.value = item.url;
          fetchInfo(item.url);
        },
      });
    }
    items.push('-');
    items.push({
      label: 'Remove from library',
      icon: 'x',
      action: async () => {
        await api.removeItem(item.id);
        toast('Removed from library (file kept)', 'info', 2200);
      },
    });
    if (!item.missing)
      items.push({
        label: 'Move file to trash',
        icon: 'trash',
        danger: true,
        action: async () => {
          try {
            await api.trashItem(item.id);
            toast('File moved to the Recycle Bin', 'success', 2400);
          } catch (err) {
            toast(cleanErr(err), 'error');
          }
        },
      });
    openMenu(anchor, items);
  }

  let searchTimer;
  $('#lib-search').addEventListener('input', (e) => {
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => {
      state.lib.q = e.target.value;
      renderLibrary();
    }, 120);
  });
  $('#lib-filter').addEventListener('click', (e) => {
    const b = e.target.closest('button');
    if (!b) return;
    state.lib.filter = b.dataset.value;
    renderLibrary();
  });
  $('#lib-site').addEventListener('change', (e) => {
    state.lib.site = e.target.value;
    renderLibrary();
  });
  $('#lib-sort').addEventListener('change', (e) => {
    state.lib.sort = e.target.value;
    renderLibrary();
  });
  $('#lib-view').addEventListener('click', async (e) => {
    const b = e.target.closest('button');
    if (!b) return;
    await saveSetting({ libraryView: b.dataset.value });
    renderLibrary();
  });
  $('#lib-size').addEventListener('click', async (e) => {
    const b = e.target.closest('button');
    if (!b) return;
    await saveSetting({ cardSize: b.dataset.value });
    renderLibrary();
  });
  $('#lib-open-folder').addEventListener('click', () => api.openFolder());

  const scanBtn = $('#lib-scan');
  scanBtn.addEventListener('click', async () => {
    scanBtn.disabled = true;
    $('.lbl', scanBtn).textContent = 'Scanning…';
    try {
      const added = await api.scanFolder();
      toast(added ? `Added ${added} file${added === 1 ? '' : 's'} from your folder` : 'No new files found in your folder', added ? 'success' : 'info');
    } catch (err) {
      toast(cleanErr(err), 'error');
    } finally {
      scanBtn.disabled = false;
      $('.lbl', scanBtn).textContent = 'Scan folder';
    }
  });
  api.on('library:scan', ({ done, total }) => {
    $('.lbl', scanBtn).textContent = `Scanning ${done + 1}/${total}…`;
  });

  /* ================================================================
     Playlists
     ================================================================ */
  const PL_COLORS = ['#10b981', '#6366f1', '#0ea5e9', '#f59e0b', '#ef4444', '#ec4899', '#a855f7', '#84cc16'];
  const plColor = (p) => p.color || PL_COLORS[[...p.id].reduce((a, c) => a + c.charCodeAt(0), 0) % PL_COLORS.length];
  const isSong = (i) => i.type === 'audio' || !!i.music;
  const plural = (n, one, many = `${one}s`) => `${n} ${n === 1 ? one : many}`;
  const byId = (id) => state.library.find((i) => i.id === id);
  const getPlaylist = (id) => state.playlists.find((p) => p.id === id);
  const playlistItems = (p) => p.itemIds.map(byId).filter(Boolean);
  function fmtLong(sec) {
    const m = Math.round((sec || 0) / 60);
    return m < 60 ? `${Math.max(m, sec ? 1 : 0)} min` : `${Math.floor(m / 60)} h ${m % 60} min`;
  }

  async function loadPlaylists() {
    try {
      state.playlists = await api.listPlaylists();
    } catch (err) {
      state.playlists = [];
      toast(cleanErr(err), 'error');
    }
    renderSidePlaylists();
    if (state.view === 'playlist') {
      if (getPlaylist(state.playlistId)) renderPlaylist();
      else setView('library');
    }
  }
  api.on('playlists:changed', (info) => {
    api.getSettings().then((s) => (state.settings = s)); // removing the music playlist also turns its setting off
    loadPlaylists();
    if (info && info.joined && info.joined.length) toast(`Added to ${info.joined.map((n) => `“${n}”`).join(', ')}`, 'success', 2600);
  });

  function coverHtml(p, cls = '') {
    const thumbs = playlistItems(p).map((i) => i.thumbUrl).filter(Boolean).slice(0, 4);
    const n = thumbs.length >= 4 ? 4 : Math.min(thumbs.length, 1);
    return `<div class="cover-mosaic n${n} ${cls}" style="--c:${esc(plColor(p))}">${
      n ? thumbs.slice(0, n).map((t) => `<img src="${esc(t)}" alt="" loading="lazy" draggable="false" referrerpolicy="no-referrer">`).join('') : icon('listMusic')
    }</div>`;
  }

  function renderSidePlaylists() {
    const root = $('#side-playlists');
    root.innerHTML = state.playlists.length
      ? state.playlists
          .map(
            (p) => `<button class="side-item ${state.view === 'playlist' && state.playlistId === p.id ? 'active' : ''}" data-pl="${esc(p.id)}" title="${esc(p.name)}">
              ${coverHtml(p, 'xs')}<span class="side-name">${esc(p.name)}</span>${p.rule && p.rule.enabled ? `<span class="side-auto" title="Adds matching downloads by itself">${icon('sparkles')}</span>` : ''}<span class="nav-count">${p.itemIds.length || ''}</span></button>`
          )
          .join('')
      : `<button class="side-empty" data-new>${icon('plus')}<span>Create your first playlist</span></button>`;
  }
  $('#pl-new').addEventListener('click', () => newPlaylist());
  $('#side-playlists').addEventListener('click', (e) => {
    if (e.target.closest('[data-new]')) return newPlaylist();
    const b = e.target.closest('[data-pl]');
    if (b) openPlaylist(b.dataset.pl);
  });
  $('#side-playlists').addEventListener('contextmenu', (e) => {
    const b = e.target.closest('[data-pl]');
    if (!b) return;
    e.preventDefault();
    playlistMenu(pointAnchor(e), getPlaylist(b.dataset.pl));
  });
  const pointAnchor = (e) => ({ getBoundingClientRect: () => ({ left: e.clientX, right: e.clientX + 210, top: e.clientY, bottom: e.clientY }) });

  function openPlaylist(id) {
    state.playlistId = id;
    setView('playlist');
  }

  /* ---- create / edit ---- */
  const squash = (t) => String(t || '').normalize('NFKD').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, '');
  function ruleMatches(rule) {
    const words = rule.words.map(squash).filter(Boolean);
    if (!words.length && !rule.music) return [];
    return state.library.filter((i) => {
      if (rule.type !== 'any' && i.type !== rule.type) return false;
      if (rule.music && i.music) return true;
      const ch = squash(`${i.uploader || ''} ${i.meta?.channel || ''}`);
      const ti = squash(i.title);
      return words.some((w) => (rule.where !== 'title' && ch.includes(w)) || (rule.where !== 'channel' && ti.includes(w)));
    });
  }

  /** Name, description, color and the auto-add rule. Resolves to the values, or null when canceled. */
  function playlistDialog(p = null, preset = {}) {
    return new Promise((resolve) => {
      const v = p || { name: preset.name || '', description: '', color: '', rule: { enabled: false, music: false, words: [], where: 'any', type: 'any' } };
      let color = v.color || (p ? plColor(p) : PL_COLORS[state.playlists.length % PL_COLORS.length]);
      const opt = (val, label, cur) => `<option value="${val}" ${val === cur ? 'selected' : ''}>${label}</option>`;
      const wrap = document.createElement('div');
      wrap.className = 'dialog-backdrop';
      wrap.innerHTML = `<form class="dialog pl-dialog" role="dialog" aria-modal="true">
        <h3>${p ? 'Edit playlist' : 'New playlist'}</h3>
        <label class="dlg-field"><span>Name</span><input class="input" name="name" maxlength="80" value="${esc(v.name)}" placeholder="CaseOh vids" spellcheck="false"></label>
        <label class="dlg-field"><span>Description</span><input class="input" name="description" maxlength="300" value="${esc(v.description)}" placeholder="Optional" spellcheck="false"></label>
        <div class="dlg-field"><span>Color</span><div class="swatches">${PL_COLORS.map((c) => `<button type="button" class="swatch ${c === color ? 'active' : ''}" style="--c:${c}" data-c="${c}" title="${c}"></button>`).join('')}</div></div>
        <div class="dlg-auto">
          <div class="setting-text"><div class="setting-label">${icon('sparkles')}Fill it automatically</div><div class="setting-desc">New downloads that match go straight into this playlist.</div></div>
          <label class="switch"><input type="checkbox" name="auto" ${v.rule.enabled ? 'checked' : ''}><span></span></label>
        </div>
        <div class="dlg-rule" ${v.rule.enabled ? '' : 'hidden'}>
          <label class="dialog-check" style="margin-bottom:12px"><input type="checkbox" name="music" ${v.rule.music ? 'checked' : ''}><span>All music: songs and music videos</span></label>
          <label class="dlg-field"><span>Words to look for</span><input class="input" name="words" value="${esc(v.rule.words.join(', '))}" placeholder="caseoh" spellcheck="false"></label>
          <div class="dlg-two">
            <label class="dlg-field"><span>Look in</span><div class="select-wrap"><select name="where">${opt('any', 'Channel or title', v.rule.where)}${opt('channel', 'Channel only', v.rule.where)}${opt('title', 'Title only', v.rule.where)}</select></div></label>
            <label class="dlg-field"><span>Add</span><div class="select-wrap"><select name="type">${opt('any', 'Video and audio', v.rule.type)}${opt('video', 'Video only', v.rule.type)}${opt('audio', 'Audio only', v.rule.type)}</select></div></label>
          </div>
          <p class="dlg-match"></p>
        </div>
        <div class="dialog-actions"><button type="button" class="btn btn-ghost" data-cancel>Cancel</button><button type="submit" class="btn btn-primary">${p ? 'Save' : 'Create'}</button></div>
      </form>`;
      document.body.appendChild(wrap);
      const f = $('form', wrap);
      const el = f.elements;
      const values = () => ({
        name: el.name.value.trim(),
        description: el.description.value.trim(),
        color,
        rule: { enabled: el.auto.checked, music: el.music.checked, words: el.words.value.split(',').map((w) => w.trim()).filter(Boolean), where: el.where.value, type: el.type.value },
      });
      const sync = () => {
        $('.dlg-rule', wrap).hidden = !el.auto.checked;
        const rule = values().rule;
        const n = ruleMatches(rule).length;
        $('.dlg-match', wrap).textContent = !rule.words.length && !rule.music ? 'Separate words with commas. Any one of them is enough.' : n ? `${plural(n, 'item')} already in your library ${n === 1 ? 'matches and gets' : 'match and get'} added now.` : 'Nothing in your library matches yet. New downloads will.';
      };
      el.auto.addEventListener('change', () => {
        // "CaseOh vids" → "CaseOh": a sensible first guess the user can change
        if (el.auto.checked && !p && /\b(music|songs?)\b/i.test(el.name.value)) el.music.checked = true;
        if (el.auto.checked && !el.music.checked && !el.words.value.trim()) el.words.value = el.name.value.replace(/\b(vids?|videos?|playlist|songs?|music|clips?|mix|stuff|favorites?)\b/gi, '').trim();
        sync();
      });
      f.addEventListener('input', sync);
      sync();
      $('.swatches', wrap).addEventListener('click', (e) => {
        const b = e.target.closest('[data-c]');
        if (!b) return;
        color = b.dataset.c;
        $$('.swatch', wrap).forEach((s) => s.classList.toggle('active', s === b));
      });
      const done = (r) => {
        wrap.remove();
        document.removeEventListener('keydown', onKey, true);
        resolve(r);
      };
      const onKey = (e) => {
        if (e.key !== 'Escape') return;
        e.stopPropagation();
        done(null);
      };
      document.addEventListener('keydown', onKey, true);
      wrap.addEventListener('mousedown', (e) => e.target === wrap && done(null));
      $('[data-cancel]', wrap).addEventListener('click', () => done(null));
      f.addEventListener('submit', (e) => {
        e.preventDefault();
        if (!el.name.value.trim()) return el.name.focus();
        done(values());
      });
      setTimeout(() => el.name.focus(), 0);
    });
  }

  /** Asks for a new playlist and creates it (optionally with items). Resolves to the playlist or null. */
  async function newPlaylist({ itemIds = [], name = '', open = true } = {}) {
    const data = await playlistDialog(null, { name });
    if (!data) return null;
    try {
      const p = await api.createPlaylist({ ...data, itemIds });
      await loadPlaylists();
      toast(itemIds.length ? `Created “${p.name}” with ${plural(itemIds.length, 'item')}` : `Created “${p.name}”`, 'success', 2200);
      if (open) openPlaylist(p.id);
      return p;
    } catch (err) {
      toast(cleanErr(err), 'error');
      return null;
    }
  }

  async function editPlaylist(p) {
    const data = await playlistDialog(p);
    if (!data) return;
    try {
      await api.updatePlaylist(p.id, data);
      await loadPlaylists();
    } catch (err) {
      toast(cleanErr(err), 'error');
    }
  }

  async function addTo(p, ids) {
    const added = await api.addToPlaylist(p.id, ids);
    toast(added ? `Added ${ids.length > 1 ? plural(added, 'item') : ''} to “${p.name}”`.replace('  ', ' ') : `Already in “${p.name}”`, added ? 'success' : 'info', 2200);
  }

  /** The "Add to playlist" menu for one or more items. */
  function addToMenu(anchor, ids) {
    openMenu(anchor, [
      { label: 'New playlist…', icon: 'plus', action: () => newPlaylist({ itemIds: ids, open: false }) },
      ...(state.playlists.length ? ['-'] : []),
      ...state.playlists.map((p) => {
        const has = ids.every((id) => p.itemIds.includes(id));
        return { label: p.name, icon: has ? 'check' : 'listMusic', action: () => (has ? api.removeFromPlaylist(p.id, ids).then(() => toast(`Removed from “${p.name}”`, 'info', 2000)) : addTo(p, ids)) };
      }),
    ]);
  }

  function playlistMenu(anchor, p) {
    if (!p) return;
    const items = playlistItems(p).filter((i) => !i.missing);
    openMenu(anchor, [
      ...(items.length
        ? [
            { label: 'Play all', icon: 'play', action: () => playPlaylist(p) },
            { label: 'Shuffle', icon: 'shuffle', action: () => playPlaylist(p, { shuffle: true }) },
            '-',
          ]
        : []),
      { label: 'Edit…', icon: 'edit', action: () => editPlaylist(p) },
      {
        label: 'Export for other players',
        icon: 'external',
        action: async () => {
          try {
            const n = await api.exportPlaylist(p.id);
            if (n != null) toast(`Exported ${plural(n, 'item')}`, 'success');
          } catch (err) {
            toast(cleanErr(err), 'error');
          }
        },
      },
      '-',
      {
        label: 'Delete playlist',
        icon: 'trash',
        danger: true,
        action: async () => {
          const ok = await confirmDialog({ title: `Delete “${p.name}”?`, text: 'Only the playlist goes away. The videos and music in it stay in your library.', ok: 'Delete', danger: true });
          if (!ok) return;
          await api.removePlaylist(p.id);
          toast(`Deleted “${p.name}”`, 'info', 2200);
        },
      },
    ]);
  }

  function playPlaylist(p, { shuffle = null, startId = null } = {}) {
    const items = playlistItems(p).filter((i) => !i.missing);
    if (!items.length) return;
    if (shuffle != null) setShuffle(shuffle, false);
    const first = (startId && items.find((i) => i.id === startId)) || (queueOpts.shuffle ? items[Math.floor(Math.random() * items.length)] : items[0]);
    const cover = items.every(isSong); // a playlist of songs plays like music, not like videos
    openPlayer(first, { bar: cover, queue: { ids: items.map((i) => i.id), label: p.name, playlistId: p.id, cover } });
  }

  /* ---- choose what goes into a playlist ---- */
  function pickItems(p, { songs = playlistItems(p).some(isSong) || p.rule?.music } = {}) {
    const all = state.library.filter((i) => !i.missing).sort((a, b) => (songs ? isSong(b) - isSong(a) : 0) || b.addedAt - a.addedAt);
    const chosen = new Set();
    const wrap = document.createElement('div');
    wrap.className = 'dialog-backdrop';
    wrap.innerHTML = `<div class="dialog pick" role="dialog" aria-modal="true"><h3>Add to “${esc(p.name)}”</h3>
      <label class="search">${icon('search')}<input type="search" placeholder="Search your library" spellcheck="false"></label>
      <div class="pick-list"></div>
      <div class="dialog-actions"><button class="btn btn-ghost" data-r="0">Cancel</button><button class="btn btn-primary" data-r="1" disabled>Add</button></div></div>`;
    document.body.appendChild(wrap);
    const input = $('input', wrap);
    const ok = $('[data-r="1"]', wrap);
    const draw = () => {
      const words = input.value.toLowerCase().split(/\s+/).filter(Boolean);
      const list = all.filter((i) => words.every((w) => `${i.title} ${i.uploader}`.toLowerCase().includes(w))).slice(0, 300);
      $('.pick-list', wrap).innerHTML = list.length
        ? list.map((i) => {
            const has = p.itemIds.includes(i.id);
            return `<button class="pick-item ${has || chosen.has(i.id) ? 'on' : ''}" data-id="${esc(i.id)}" ${has ? 'disabled' : ''}><span class="q-thumb sq">${icon(isSong(i) ? 'music' : 'film')}${i.thumbUrl ? `<img src="${esc(i.thumbUrl)}" alt="" loading="lazy">` : ''}</span>
              <span class="q-text"><b>${esc(i.title)}</b><em>${esc([has ? 'Already added' : i.uploader, fmtDuration(i.duration)].filter(Boolean).join(' · '))}</em></span><i class="pick-box">${icon('check')}</i></button>`;
          }).join('')
        : `<p class="muted pick-none">${all.length ? 'Nothing found' : 'Your library is empty'}</p>`;
    };
    const done = async (yes) => {
      wrap.remove();
      document.removeEventListener('keydown', onKey, true);
      if (yes && chosen.size) await addTo(p, [...chosen]);
    };
    const onKey = (e) => {
      if (e.key !== 'Escape') return;
      e.stopPropagation();
      done(false);
    };
    document.addEventListener('keydown', onKey, true);
    input.addEventListener('input', draw);
    wrap.addEventListener('mousedown', (e) => e.target === wrap && done(false));
    wrap.addEventListener('click', (e) => {
      const r = e.target.closest('[data-r]');
      if (r) return done(r.dataset.r === '1');
      const b = e.target.closest('.pick-item');
      if (!b || b.disabled) return;
      if (chosen.has(b.dataset.id)) chosen.delete(b.dataset.id);
      else chosen.add(b.dataset.id);
      b.classList.toggle('on', chosen.has(b.dataset.id));
      ok.disabled = !chosen.size;
      ok.textContent = chosen.size ? `Add ${chosen.size}` : 'Add';
    });
    draw();
    input.focus();
  }

  /* ================================================================
     Music: songs, their playlists, and one tap to play
     ================================================================ */
  state.music = { q: '', sort: 'newest' };
  function songList() {
    const words = state.music.q.toLowerCase().split(/\s+/).filter(Boolean);
    const by = {
      title: (a, b) => a.title.localeCompare(b.title),
      channel: (a, b) => (a.uploader || '~').localeCompare(b.uploader || '~') || a.title.localeCompare(b.title),
      recent: (a, b) => (b.lastPlayedAt || 0) - (a.lastPlayedAt || 0) || b.addedAt - a.addedAt,
      favorites: (a, b) => !!b.favorite - !!a.favorite || b.addedAt - a.addedAt,
    }[state.music.sort] || ((a, b) => b.addedAt - a.addedAt);
    return state.library.filter((i) => isSong(i) && words.every((w) => `${i.title} ${i.uploader}`.toLowerCase().includes(w))).sort(by);
  }
  function renderMusic() {
    const all = state.library.filter(isSong);
    const list = songList();
    const playable = list.some((i) => !i.missing);
    const secs = all.reduce((s, i) => s + (i.duration || 0), 0);
    $('#music-stats').textContent = all.length ? [plural(all.length, 'song'), fmtLong(secs)].filter(Boolean).join(' · ') : 'Songs and music videos you download show up here.';
    $('#music-play').disabled = $('#music-shuffle').disabled = !playable;
    $('#music-tools').hidden = !all.length;
    const pls = state.playlists.filter((p) => p.rule?.music || !p.itemIds.length || playlistItems(p).some(isSong));
    $('#music-playlists').innerHTML = `${pls
      .map((p) => `<div class="mu-pl" data-pl="${esc(p.id)}"><button class="mu-open" title="${esc(p.name)}">${coverHtml(p)}<b>${esc(p.name)}</b><em>${plural(p.itemIds.length, 'item')}</em></button>
        ${p.itemIds.length ? `<button class="mu-go" title="Play ${esc(p.name)}">${icon('play')}</button>` : ''}</div>`)
      .join('')}<div class="mu-pl"><button class="mu-open" data-new><div class="cover-mosaic mu-new">${icon('plus')}</div><b>New playlist</b><em>Pick your songs</em></button></div>`;
    $('#music-rows').innerHTML = list
      .map((i, n) => `<div class="pl-row song ${i.missing ? 'missing' : ''} ${player.item?.id === i.id ? 'now' : ''}" data-id="${esc(i.id)}" draggable="true">
        <span class="pl-n"><b>${n + 1}</b><button class="pl-go" data-play title="Play">${icon('play')}</button></span>
        ${thumbHtml(i.thumbUrl, { fallback: 'music' })}
        <div class="pl-t"><div class="row-title" title="${esc(i.title)}">${esc(i.title)}</div><div class="row-sub">${i.missing ? '<span class="missing-tag">File missing</span>' : esc(i.uploader || siteOf(i))}</div></div>
        <span class="pl-dur">${fmtDuration(i.duration)}</span>
        <button class="icon-btn ${i.favorite ? 'fav-on' : ''}" data-fav title="${i.favorite ? 'Remove from favorites' : 'Add to favorites'}">${icon('star')}</button>
        <button class="icon-btn" data-queue title="Add to queue">${icon('queue')}</button>
        <button class="icon-btn" data-more title="More">${icon('more')}</button>
      </div>`)
      .join('');
    $('#music-empty').hidden = !!list.length;
    $('#music-empty-title').textContent = all.length ? 'No matches' : 'No music yet';
    $('#music-empty-text').textContent = all.length ? 'Try another word.' : 'Paste a link on the Download page and choose Audio. Music videos are collected here too.';
  }
  /** Songs play in the bar at the bottom, with their cover instead of a video. */
  function playSongs(list, item, { shuffle = null } = {}) {
    const items = list.filter((i) => !i.missing);
    if (!items.length) return;
    if (shuffle != null) setShuffle(shuffle, false);
    const first = item || (queueOpts.shuffle ? items[Math.floor(Math.random() * items.length)] : items[0]);
    openPlayer(first, { bar: true, queue: { ids: items.map((i) => i.id), label: 'Music', cover: true } });
  }
  $('#music-play').addEventListener('click', () => playSongs(songList(), null, { shuffle: false }));
  $('#music-shuffle').addEventListener('click', () => playSongs(songList(), null, { shuffle: true }));
  let musicTimer;
  $('#music-search').addEventListener('input', (e) => {
    clearTimeout(musicTimer);
    musicTimer = setTimeout(() => {
      state.music.q = e.target.value;
      renderMusic();
    }, 100);
  });
  $('#music-sort').addEventListener('change', (e) => {
    state.music.sort = e.target.value;
    renderMusic();
  });
  $('#music-playlists').addEventListener('click', async (e) => {
    if (e.target.closest('[data-new]')) {
      const p = await newPlaylist();
      if (p) pickItems(getPlaylist(p.id) || p, { songs: true });
      return;
    }
    const p = getPlaylist(e.target.closest('[data-pl]')?.dataset.pl);
    if (p) e.target.closest('.mu-go') ? playPlaylist(p) : openPlaylist(p.id);
  });
  $('#music-playlists').addEventListener('contextmenu', (e) => {
    const p = getPlaylist(e.target.closest('[data-pl]')?.dataset.pl);
    if (!p) return;
    e.preventDefault();
    playlistMenu(pointAnchor(e), p);
  });
  $('#music-rows').addEventListener('click', async (e) => {
    const item = findItem(e.target);
    if (!item) return;
    const more = e.target.closest('[data-more]');
    if (more) return libraryMenu(more, item);
    if (item.missing) return;
    if (e.target.closest('[data-queue]')) return addToQueue([item]);
    if (e.target.closest('[data-fav]')) {
      await toggleFavorite(item);
      return renderMusic();
    }
    if (player.item?.id === item.id) return togglePlay();
    playSongs(songList(), item);
  });
  $('#music-rows').addEventListener('contextmenu', (e) => {
    const item = findItem(e.target);
    if (!item) return;
    e.preventDefault();
    libraryMenu(pointAnchor(e), item);
  });

  /* ---- playlist page ---- */
  function renderPlaylist() {
    const p = getPlaylist(state.playlistId);
    const root = $('#playlist-root');
    if (!p) return (root.innerHTML = '');
    const items = playlistItems(p);
    const secs = items.reduce((s, i) => s + (i.duration || 0), 0);
    const size = items.reduce((s, i) => s + (i.missing ? 0 : i.size || 0), 0);
    const playable = items.some((i) => !i.missing);
    const auto = p.rule && p.rule.enabled;
    root.innerHTML = `
      <header class="pl-hero" style="--c:${esc(plColor(p))}">
        ${coverHtml(p)}
        <div class="pl-info">
          <div class="pl-kind">Playlist${auto ? `<span class="pl-auto">${icon('sparkles')}Adds ${[p.rule.music ? 'music' : '', p.rule.words.length ? `“${esc(p.rule.words.join('”, “'))}”` : ''].filter(Boolean).join(' and ')} by itself</span>` : ''}</div>
          <h1>${esc(p.name)}</h1>
          ${p.description ? `<p class="pl-desc">${esc(p.description)}</p>` : ''}
          <p class="muted">${[plural(items.length, 'item'), secs ? fmtLong(secs) : '', fmtBytes(size)].filter(Boolean).join(' · ')}</p>
          <div class="pl-actions">
            <button class="btn btn-primary" data-pa="play" ${playable ? '' : 'disabled'}>${icon('play')}Play all</button>
            <button class="btn btn-outline" data-pa="shuffle" ${playable ? '' : 'disabled'}>${icon('shuffle')}Shuffle</button>
            <button class="btn btn-ghost" data-pa="add">${icon('plus')}Add</button>
            <button class="btn btn-ghost" data-pa="links">${icon('link')}Add links</button>
            <button class="btn btn-ghost" data-pa="edit">${icon('edit')}Edit</button>
            <button class="icon-btn" data-pa="more" title="More">${icon('more')}</button>
          </div>
        </div>
      </header>
      ${
        items.length
          ? `<div class="pl-rows">${items
              .map(
                (i, n) => `<div class="pl-row ${i.missing ? 'missing' : ''} ${player.item?.id === i.id ? 'now' : ''}" data-id="${esc(i.id)}" draggable="true">
                  <span class="pl-n"><b>${n + 1}</b><button class="pl-go" data-play title="Play">${icon('play')}</button></span>
                  ${thumbHtml(i.thumbUrl, { fallback: i.type === 'audio' ? 'music' : 'film' })}
                  <div class="pl-t"><div class="row-title" title="${esc(i.title)}">${esc(i.title)}</div><div class="row-sub">${i.missing ? '<span class="missing-tag">File missing</span>' : esc([i.uploader || siteName(i.extractor, i.url), i.watched ? 'Watched' : ''].filter(Boolean).join(' · '))}</div></div>
                  <span class="pl-dur">${fmtDuration(i.duration)}</span>
                  <button class="icon-btn" data-drop title="Remove from this playlist">${icon('x')}</button>
                  <button class="icon-btn" data-more title="More">${icon('more')}</button>
                </div>`
              )
              .join('')}</div><p class="muted pl-hint">Drag rows to change the order.</p>`
          : `<div class="empty"><div class="empty-icon">${icon('listMusic')}</div><p class="empty-title">Nothing here yet</p>
              <p class="muted">${auto ? 'Matching downloads show up here by themselves.' : 'Drag videos from your library onto this playlist, or use “Add to playlist”.'}</p>
              <button class="btn btn-soft" data-pa="add">${icon('plus')}Add from your library</button>
              <button class="btn btn-ghost" data-pa="links">${icon('link')}Add links</button></div>`
      }`;
  }

  $('#playlist-root').addEventListener('click', async (e) => {
    const p = getPlaylist(state.playlistId);
    if (!p) return;
    const act = e.target.closest('[data-pa]');
    if (act) {
      const a = act.dataset.pa;
      if (a === 'play') playPlaylist(p, { shuffle: false });
      else if (a === 'shuffle') playPlaylist(p, { shuffle: true });
      else if (a === 'add') pickItems(p);
      else if (a === 'links') linksDialog(p);
      else if (a === 'edit') editPlaylist(p);
      else if (a === 'more') playlistMenu(act, p);
      return;
    }
    const item = findItem(e.target);
    if (!item) return;
    if (e.target.closest('[data-play]')) return playPlaylist(p, { startId: item.id });
    if (e.target.closest('[data-drop]')) {
      const order = [...p.itemIds];
      await api.removeFromPlaylist(p.id, [item.id]);
      toast('Removed from playlist', 'info', 5000, {
        label: 'Undo',
        action: async () => {
          await api.addToPlaylist(p.id, [item.id]);
          await api.reorderPlaylist(p.id, order);
        },
      });
      return;
    }
    const more = e.target.closest('[data-more]');
    if (more) libraryMenu(more, item);
  });
  $('#playlist-root').addEventListener('dblclick', (e) => {
    const item = findItem(e.target);
    const p = getPlaylist(state.playlistId);
    if (item && p && !e.target.closest('button')) playPlaylist(p, { startId: item.id });
  });
  $('#playlist-root').addEventListener('contextmenu', (e) => {
    const item = findItem(e.target);
    if (!item) return;
    e.preventDefault();
    libraryMenu(pointAnchor(e), item);
  });

  /* ---- drag library items onto playlists, and rows into a new order ---- */
  document.addEventListener('dragstart', (e) => {
    const host = e.target.closest?.('.card[data-id], .row[data-id], .pl-row[data-id]');
    if (!host) return;
    const id = host.dataset.id;
    state.drag = { ids: state.sel.has(id) ? [...state.sel] : [id], row: host.classList.contains('pl-row') ? host : null };
    e.dataTransfer.effectAllowed = 'copyMove';
    e.dataTransfer.setData('text/x-stashr', id);
    document.body.classList.add('dragging-item');
    host.classList.add('drag-src');
  });
  document.addEventListener('dragend', () => {
    state.drag = null;
    document.body.classList.remove('dragging-item');
    $$('.drag-src, .drop-on, .drop-before, .drop-after').forEach((x) => x.classList.remove('drag-src', 'drop-on', 'drop-before', 'drop-after'));
  });
  document.addEventListener('dragover', (e) => {
    if (!state.drag) return;
    e.preventDefault();
    $$('.drop-on, .drop-before, .drop-after').forEach((x) => x.classList.remove('drop-on', 'drop-before', 'drop-after'));
    const side = e.target.closest?.('[data-pl]');
    if (side) return side.classList.add('drop-on');
    const row = state.drag.row && e.target.closest?.('.pl-row');
    if (row && row !== state.drag.row) {
      const r = row.getBoundingClientRect();
      row.classList.add(e.clientY < r.top + r.height / 2 ? 'drop-before' : 'drop-after');
    }
  });
  document.addEventListener('drop', async (e) => {
    const drag = state.drag;
    if (!drag) return;
    e.preventDefault();
    const side = e.target.closest?.('[data-pl]');
    if (side) {
      const p = getPlaylist(side.dataset.pl);
      if (p) addTo(p, drag.ids);
      return;
    }
    const row = drag.row && e.target.closest?.('.pl-row');
    const p = row && getPlaylist(state.playlistId);
    if (!p || row === drag.row) return;
    const r = row.getBoundingClientRect();
    const order = p.itemIds.filter((i) => i !== drag.ids[0]);
    order.splice(order.indexOf(row.dataset.id) + (e.clientY < r.top + r.height / 2 ? 0 : 1), 0, drag.ids[0]);
    p.itemIds = order;
    renderPlaylist();
    await api.reorderPlaylist(p.id, order);
  });

  /* ================================================================
     Selecting several items
     ================================================================ */
  function setSelecting(on) {
    state.selecting = on;
    if (!on) state.sel.clear();
    renderLibrary();
  }
  function toggleSelected(id) {
    if (state.sel.has(id)) state.sel.delete(id);
    else state.sel.add(id);
    if (!state.selecting) return setSelecting(true);
    syncSelection();
  }
  function syncSelection() {
    for (const id of [...state.sel]) if (!byId(id)) state.sel.delete(id);
    $('#view-library').classList.toggle('selecting', state.selecting);
    $$('#library-items .card, #library-items .row').forEach((el) => el.classList.toggle('sel', state.sel.has(el.dataset.id)));
    $('#lib-select').classList.toggle('on', state.selecting);
    const n = state.sel.size;
    $('#sel-bar').hidden = !state.selecting;
    $('#sel-count').textContent = n ? `${n} selected` : 'Select items';
    $$('#sel-bar [data-need]').forEach((b) => (b.disabled = !n));
  }
  $('#lib-select').addEventListener('click', () => setSelecting(!state.selecting));
  $('#sel-bar').addEventListener('click', async (e) => {
    const b = e.target.closest('[data-sel]');
    if (!b) return;
    const ids = (state.visible || []).filter((i) => state.sel.has(i.id)).map((i) => i.id);
    try {
      switch (b.dataset.sel) {
        case 'all':
          state.sel = new Set((state.visible || []).map((i) => i.id));
          return syncSelection();
        case 'playlist':
          return addToMenu(b, ids);
        case 'favorite': {
          const on = !ids.every((id) => byId(id)?.favorite);
          for (const id of ids) await api.updateItem(id, { favorite: on });
          toast(on ? `Added ${plural(ids.length, 'item')} to favorites` : 'Removed from favorites', 'success', 2000);
          break;
        }
        case 'watched': {
          const on = !ids.every((id) => byId(id)?.watched);
          for (const id of ids) await api.updateItem(id, { watched: on, position: 0 });
          toast(on ? 'Marked as watched' : 'Marked as unwatched', 'success', 2000);
          break;
        }
        case 'remove':
          await api.removeItem(ids);
          toast(`Removed ${plural(ids.length, 'item')} from the library (files kept)`, 'info', 2600);
          break;
        case 'trash': {
          const ok = await confirmDialog({ title: `Move ${plural(ids.length, 'file')} to the trash?`, text: 'They leave your library and playlists. You can still restore them from the trash.', ok: 'Move to trash', danger: true });
          if (!ok) return;
          await api.trashItem(ids);
          toast(`Moved ${plural(ids.length, 'file')} to the trash`, 'success', 2400);
          break;
        }
        default:
          break;
      }
      setSelecting(false);
    } catch (err) {
      toast(cleanErr(err), 'error');
    }
  });

  /* ================================================================
     Play queue: what comes before and after, shuffle and repeat
     ================================================================ */
  const queueOpts = { shuffle: false, repeat: 'off' }; // restored in init()
  const shuffled = (list) => {
    const a = [...list];
    for (let i = a.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [a[i], a[j]] = [a[j], a[i]];
    }
    return a;
  };
  function setQueue(q, currentId) {
    // Songs someone queued by hand stay next, also when another list starts.
    const added = (player.queue?.added || []).filter((i) => i !== currentId && byId(i));
    const base = (q.ids.includes(currentId) ? q.ids : [currentId, ...q.ids]).filter((i) => !added.includes(i));
    const ids = queueOpts.shuffle ? [currentId, ...shuffled(base.filter((i) => i !== currentId))] : [...base];
    ids.splice(ids.indexOf(currentId) + 1, 0, ...added);
    player.queue = { ...q, base, ids, added };
  }
  function setShuffle(on, announce = true) {
    queueOpts.shuffle = on;
    store.set('shuffle', on ? '1' : '0');
    const q = player.queue;
    if (q && player.item) {
      const cur = player.item.id;
      setQueue({ ...q, ids: q.base }, cur);
    }
    if (announce && player.item) osd(on ? 'Shuffle on' : 'Shuffle off');
    syncQueue();
  }
  function cycleRepeat() {
    queueOpts.repeat = { off: 'all', all: 'one', one: 'off' }[queueOpts.repeat];
    store.set('repeat', queueOpts.repeat);
    osd({ off: 'Repeat off', all: 'Repeat all', one: 'Repeat this one' }[queueOpts.repeat]);
    syncQueue();
  }
  const queueItems = () => (player.queue ? player.queue.ids.map(byId).filter((i) => i && !i.missing) : []);
  function neighbor(dir) {
    if (!player.item) return null;
    const list = queueItems();
    const idx = list.findIndex((i) => i.id === player.item.id);
    if (idx < 0) return null;
    const next = list[idx + dir];
    if (next) return next;
    return queueOpts.repeat === 'all' && list.length > 1 ? list[(idx + dir + list.length) % list.length] : null;
  }
  function queueUp(items, first) {
    const q = player.queue;
    const ids = items.map((i) => i.id).filter((i) => i !== player.item?.id);
    if (!ids.length) return false;
    q.added = q.added.filter((i) => !ids.includes(i));
    q.added = first ? [...ids, ...q.added] : [...q.added, ...ids];
    q.base = q.base.filter((i) => !ids.includes(i));
    q.ids = q.ids.filter((i) => !q.added.includes(i));
    q.ids.splice(q.ids.indexOf(player.item.id) + 1, 0, ...q.added);
    syncQueue();
    return true;
  }
  function playNext(item) {
    if (player.item && queueUp([item], true)) toast('Playing next', 'success', 1600);
  }
  /** Plays after the current song and whatever was queued before. With nothing playing, it starts. */
  function addToQueue(items) {
    items = items.filter((i) => !i.missing);
    if (!items.length) return;
    if (!player.item) return playSongs(items, items[0]);
    if (queueUp(items, false)) toast(items.length > 1 ? `Added ${items.length} to the queue` : 'Added to the queue', 'success', 1600);
  }
  function dropFromQueue(ids) {
    const q = player.queue;
    if (!q) return;
    for (const key of ['ids', 'base', 'added']) q[key] = q[key].filter((i) => !ids.includes(i));
    syncQueue();
  }
  function moveInQueue(id, beforeId) {
    const q = player.queue;
    if (!q || id === beforeId) return;
    q.ids = q.ids.filter((i) => i !== id);
    q.ids.splice(beforeId ? q.ids.indexOf(beforeId) : q.ids.length, 0, id);
    q.added = q.ids.filter((i) => q.added.includes(i));
    if (!queueOpts.shuffle) q.base = q.ids.filter((i) => !q.added.includes(i));
    syncQueue();
  }
  function syncQueue() {
    $('#pc-shuffle').classList.toggle('on', queueOpts.shuffle);
    const rep = $('#pc-repeat');
    rep.classList.toggle('on', queueOpts.repeat !== 'off');
    rep.classList.toggle('one', queueOpts.repeat === 'one');
    rep.title = { off: 'Repeat: off (R)', all: 'Repeat: everything (R)', one: 'Repeat: this one (R)' }[queueOpts.repeat];
    $('#player-prev').disabled = !neighbor(-1);
    $('#player-next').disabled = !neighbor(1);
    $('#pm-next').disabled = !neighbor(1);
    if (player.tab === 'queue' && !$('#player-info').hidden) renderQueuePanel();
  }
  function renderQueuePanel() {
    const list = queueItems();
    const cur = list.findIndex((i) => i.id === player.item?.id);
    const added = player.queue?.added || [];
    const firstAdded = list.find((i, n) => n > cur && added.includes(i.id))?.id;
    const firstRest = list.find((i, n) => n > cur && !added.includes(i.id))?.id;
    $('#pi-body').innerHTML = `<div class="q-from">Playing from <b>${esc(player.queue?.label || 'Library')}</b> · ${cur + 1} of ${list.length}</div>
      <div class="q-list">${list
        .map(
          (i, n) => `${i.id === firstAdded ? '<h4 class="q-head">Your queue<button data-qclear>Clear</button></h4>' : i.id === firstRest ? '<h4 class="q-head">Next up</h4>' : ''}<div class="q-item ${n === cur ? 'now' : n < cur ? 'past' : ''}" data-qid="${esc(i.id)}" ${n > cur ? 'draggable="true"' : ''}><button class="q-play" data-q="${esc(i.id)}"><span class="q-thumb ${isSong(i) ? 'sq' : ''}">${icon(i.type === 'audio' ? 'music' : 'film')}${i.thumbUrl ? `<img src="${esc(i.thumbUrl)}" alt="" loading="lazy">` : ''}</span>
          <span class="q-text"><b>${esc(i.title)}</b><em>${esc([i.uploader, fmtDuration(i.duration)].filter(Boolean).join(' · '))}</em></span></button>${n === cur ? '' : `<button class="q-x" data-qx="${esc(i.id)}" title="Remove from the queue">${icon('x')}</button>`}</div>`
        )
        .join('')}</div>`;
    if (player.qShown !== player.item?.id) $('.q-item.now', $('#pi-body'))?.scrollIntoView({ block: 'center' });
    player.qShown = player.item?.id;
  }
  // Drag what comes next into another order.
  const qRow = (e) => e.target.closest?.('.q-item[draggable]');
  let qDrag = null;
  $('#pi-body').addEventListener('dragstart', (e) => {
    qDrag = qRow(e)?.dataset.qid || null;
    if (!qDrag) return;
    e.stopPropagation();
    e.dataTransfer.effectAllowed = 'move';
    e.dataTransfer.setData('text/x-stashr', qDrag);
  });
  $('#pi-body').addEventListener('dragover', (e) => {
    if (!qDrag) return;
    e.preventDefault();
    e.stopPropagation();
    $$('.q-item.over').forEach((x) => x.classList.remove('over'));
    qRow(e)?.classList.add('over');
  });
  $('#pi-body').addEventListener('drop', (e) => {
    if (!qDrag) return;
    e.preventDefault();
    e.stopPropagation();
    const to = qRow(e)?.dataset.qid;
    if (to) moveInQueue(qDrag, to);
    qDrag = null;
  });
  $('#pi-body').addEventListener('dragend', () => {
    qDrag = null;
    $$('.q-item.over').forEach((x) => x.classList.remove('over'));
  });

  /* ================================================================
     Command palette (Ctrl+K) and shortcut list
     ================================================================ */
  const pal = { open: false, items: [], at: 0 };
  function paletteItems(q) {
    const go = (view) => () => {
      leavePlayer();
      setView(view);
    };
    const words = q.toLowerCase().split(/\s+/).filter(Boolean);
    const hit = (...t) => {
      const s = t.join(' ').toLowerCase();
      return words.every((w) => s.includes(w));
    };
    const out = [];
    if (isUrl(q)) out.push({ icon: 'download', label: 'Download this link', sub: q, run: () => (go('download')(), (urlInput.value = q), fetchInfo(q)) });
    const actions = [
      ['download', 'Go to Download', 'Ctrl+1', go('download')],
      ['library', 'Go to Library', 'Ctrl+2', go('library')],
      ['music', 'Go to Music', 'Ctrl+3', go('music')],
      ['settings', 'Go to Settings', 'Ctrl+4', go('settings')],
      ['plus', 'New playlist', 'Ctrl+N', () => newPlaylist()],
      ['listPlus', 'Add many links at once', '', () => (go('download')(), linksDialog())],
      ['folder', 'Open download folder', '', () => api.openFolder()],
      ['refresh', 'Scan folder for new files', '', () => (go('library')(), scanBtn.click())],
      [state.settings.theme === 'light' ? 'moon' : 'sun', 'Switch between light and dark', '', () => saveSetting({ theme: document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark' })],
      ['info', 'Keyboard shortcuts', '?', showShortcuts],
    ].filter((a) => hit(a[1]));
    out.push(...actions.map(([ic, label, sub, run]) => ({ icon: ic, label, sub, run })));
    out.push(...state.playlists.filter((p) => hit(p.name, 'playlist')).slice(0, 8).map((p) => ({ icon: 'listMusic', label: p.name, sub: plural(p.itemIds.length, 'item'), run: () => (leavePlayer(), openPlaylist(p.id)) })));
    if (words.length) {
      out.push(...state.library.filter((i) => !i.missing && hit(i.title, i.uploader)).slice(0, 12).map((i) => ({ icon: i.type === 'audio' ? 'music' : 'film', label: i.title, sub: i.uploader || '', run: () => playItem(i, state.library) })));
      out.push(
        ...SCHEMA.flatMap((sec) => sec.rows.filter((r) => hit(r.label, sec.title)).map((r) => ({ icon: 'sliders', label: r.label, sub: `Settings · ${sec.title}`, run: () => (leavePlayer(), openSettingsAt(r.label)) }))).slice(0, 6)
      );
    }
    return out;
  }
  function renderPalette() {
    pal.items = paletteItems($('#pal-input').value.trim());
    pal.at = Math.min(pal.at, Math.max(0, pal.items.length - 1));
    $('#pal-list').innerHTML = pal.items.length
      ? pal.items.map((i, n) => `<button class="pal-item ${n === pal.at ? 'at' : ''}" data-n="${n}">${icon(i.icon)}<span>${esc(i.label)}</span><em>${esc(i.sub)}</em></button>`).join('')
      : '<p class="muted pal-none">Nothing found</p>';
    $('.pal-item.at')?.scrollIntoView({ block: 'nearest' });
  }
  function openPalette() {
    pal.open = true;
    pal.at = 0;
    $('#palette').hidden = false;
    $('#pal-input').value = '';
    renderPalette();
    $('#pal-input').focus();
  }
  function closePalette() {
    pal.open = false;
    $('#palette').hidden = true;
  }
  function runPalette(n) {
    const it = pal.items[n];
    closePalette();
    if (it) it.run();
  }
  $('#open-palette').addEventListener('click', openPalette);
  $('#pal-input').addEventListener('input', () => {
    pal.at = 0;
    renderPalette();
  });
  $('#pal-input').addEventListener('keydown', (e) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      const n = pal.items.length || 1;
      pal.at = (pal.at + (e.key === 'ArrowDown' ? 1 : -1) + n) % n;
      renderPalette();
    } else if (e.key === 'Enter') runPalette(pal.at);
    else if (e.key === 'Escape') {
      e.stopPropagation();
      closePalette();
    }
  });
  $('#pal-list').addEventListener('click', (e) => {
    const b = e.target.closest('[data-n]');
    if (b) runPalette(Number(b.dataset.n));
  });
  $('#palette').addEventListener('mousedown', (e) => e.target.id === 'palette' && closePalette());

  const SHORTCUTS = [
    ['Everywhere', [['Ctrl+K', 'Search or jump anywhere'], ['Ctrl+1 / 2 / 3 / 4', 'Download, Library, Music, Settings'], ['Ctrl+L', 'Paste a link'], ['Ctrl+N', 'New playlist'], ['Ctrl+F', 'Search the library'], ['Ctrl+click', 'Select several items'], ['?', 'This list']]],
    ['Player', [['Space', 'Play or pause'], ['← →', 'Skip a few seconds (Shift: 30)'], ['J L', 'Back, forward'], ['↑ ↓', 'Volume'], ['M', 'Mute'], ['N P', 'Next, previous'], ['S', 'Shuffle'], ['R', 'Repeat'], ['F', 'Full screen'], ['I', 'Details'], ['Q', 'Up next'], ['< >', 'Speed'], ['0–9', 'Jump to 0–90%'], ['Esc', 'Shrink to the mini player']]],
  ];
  function showShortcuts() {
    if ($('.keys-dialog')) return;
    const mac = state.appInfo?.platform === 'darwin';
    const wrap = document.createElement('div');
    wrap.className = 'dialog-backdrop';
    wrap.innerHTML = `<div class="dialog keys-dialog" role="dialog" aria-modal="true"><h3>Keyboard shortcuts</h3><div class="keys">${SHORTCUTS.map(
      ([t, rows]) => `<section><h4>${t}</h4>${rows.map(([k, d]) => `<div><kbd>${esc(mac ? k.replace('Ctrl+', '⌘') : k)}</kbd><span>${esc(d)}</span></div>`).join('')}</section>`
    ).join('')}</div><div class="dialog-actions"><button class="btn btn-primary" data-ok>Close</button></div></div>`;
    document.body.appendChild(wrap);
    const done = () => {
      wrap.remove();
      document.removeEventListener('keydown', onKey, true);
    };
    const onKey = (e) => {
      if (e.key !== 'Escape' && e.key !== 'Enter') return;
      e.preventDefault();
      e.stopPropagation();
      done();
    };
    document.addEventListener('keydown', onKey, true);
    wrap.addEventListener('click', (e) => (e.target === wrap || e.target.closest('[data-ok]')) && done());
  }

  /* ---------------- Confirm dialog ---------------- */
  function confirmDialog({ title, text, checkbox = '', ok = 'OK', danger = false }) {
    return new Promise((resolve) => {
      const wrap = document.createElement('div');
      wrap.className = 'dialog-backdrop';
      wrap.innerHTML = `<div class="dialog" role="dialog" aria-modal="true">
        <h3>${esc(title)}</h3><p class="dialog-text">${esc(text)}</p>
        ${checkbox ? `<label class="dialog-check"><input type="checkbox"> ${esc(checkbox)}</label>` : ''}
        <div class="dialog-actions"><button class="btn btn-ghost" data-r="0">Cancel</button>
        <button class="btn ${danger ? 'btn-danger' : 'btn-primary'}" data-r="1">${esc(ok)}</button></div></div>`;
      document.body.appendChild(wrap);
      const done = (yes) => {
        const cb = $('input[type=checkbox]', wrap);
        wrap.remove();
        document.removeEventListener('keydown', onKey, true);
        resolve(yes ? { checked: !!(cb && cb.checked) } : null);
      };
      const onKey = (e) => {
        if (e.key === 'Escape') {
          e.stopPropagation();
          done(false);
        }
      };
      document.addEventListener('keydown', onKey, true);
      wrap.addEventListener('mousedown', (e) => e.target === wrap && done(false));
      wrap.addEventListener('click', (e) => {
        const b = e.target.closest('[data-r]');
        if (b) done(b.dataset.r === '1');
      });
      setTimeout(() => $('[data-r="1"]', wrap).focus(), 0);
    });
  }

  /* ---------------- Text dialog (rename) ---------------- */
  function askText(title, value) {
    return new Promise((resolve) => {
      const dlg = $('#dialog');
      const input = $('#dialog-input');
      $('#dialog-title').textContent = title;
      input.value = value || '';
      dlg.hidden = false;
      setTimeout(() => {
        input.focus();
        input.select();
      }, 0);
      const close = (result) => {
        dlg.hidden = true;
        $('#dialog-form').onsubmit = null;
        $('#dialog-cancel').onclick = null;
        dlg.onmousedown = null;
        resolve(result);
      };
      $('#dialog-form').onsubmit = (e) => {
        e.preventDefault();
        close(input.value.trim());
      };
      $('#dialog-cancel').onclick = () => close(null);
      dlg.onmousedown = (e) => e.target === dlg && close(null);
      input.onkeydown = (e) => e.key === 'Escape' && close(null);
    });
  }

  /* ================================================================
     Player
     ================================================================ */
  const player = { item: null, el: null, lastSave: 0, idle: null, seeking: false, details: null, token: 0, compat: false, offset: 0, queue: null, tab: 'details' };
  const SPEEDS = [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2];
  const store = {
    get: (k, d) => {
      try {
        const v = localStorage.getItem(`stashr.${k}`);
        return v == null ? d : v;
      } catch {
        return d;
      }
    },
    set: (k, v) => {
      try {
        localStorage.setItem(`stashr.${k}`, String(v));
      } catch {
        /* ignore */
      }
    },
  };
  const compact = new Intl.NumberFormat(undefined, { notation: 'compact', maximumFractionDigits: 1 });
  const fmtClock = (s) => {
    s = Math.max(0, Math.floor(s || 0));
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    const sec = String(s % 60).padStart(2, '0');
    return h ? `${h}:${String(m).padStart(2, '0')}:${sec}` : `${m}:${sec}`;
  };
  const resLabel = (h) => (!h ? '' : h >= 2000 ? '4K' : h >= 1400 ? '1440p' : h >= 1000 ? '1080p' : h >= 700 ? '720p' : `${h}p`);

  function setIcon(btn, name) {
    const span = $('span', btn) || btn;
    span.innerHTML = icon(name);
  }

  /* ---- time: in conversion mode the stream starts at player.offset ---- */
  function curTime() {
    const el = player.el;
    if (!el) return 0;
    if (player.seekTarget != null) return player.seekTarget;
    return (player.compat ? player.offset : 0) + (el.currentTime || 0);
  }
  function curDur() {
    const el = player.el;
    if (!el) return 0;
    if (!player.compat && Number.isFinite(el.duration) && el.duration > 0) return el.duration;
    return player.duration || player.item?.duration || 0;
  }

  function seekTo(t, { play = null } = {}) {
    const el = player.el;
    const d = curDur();
    if (!el || !d) return;
    t = Math.min(Math.max(0, t), Math.max(0, d - 0.3));
    hideEnd();
    if (player.compat) {
      const resume = play ?? !el.paused;
      player.offset = t;
      player.seekTarget = t;
      setSpinner(true);
      el.src = streamSrc(t);
      if (resume) el.play().catch(() => {});
    } else {
      el.currentTime = t;
      if (play) el.play().catch(() => {});
    }
    syncTime();
  }

  const streamSrc = (t) => `${player.streamUrl}?t=${t.toFixed(2)}${player.reencode ? '&enc=1' : ''}`;
  function startCompat(at) {
    const el = player.el;
    if (!el || !player.streamUrl) return false;
    player.compat = true;
    player.offset = Math.max(0, at || 0);
    setSpinner(true);
    el.src = streamSrc(player.offset);
    if (player.autoplay) el.play().catch(() => {});
    return true;
  }

  function showPlayError(decode = false) {
    const item = player.item;
    setSpinner(false);
    const hw = decode && state.settings.hardwareDecode !== false && item?.type !== 'audio';
    $('#player-media').innerHTML = hw
      ? `<div class="player-error">${icon('alert')}<b>Your graphics driver couldn’t play this video</b>
      <div>Software decoding plays it reliably. Stashr will restart and remember your place.</div>
      <div class="pe-btns"><button class="btn btn-primary" id="player-err-sw">Use software decoding</button>
      <button class="btn btn-outline" id="player-err-reveal">${icon('folder')}Show in folder</button></div></div>`
      : `<div class="player-error">${icon('alert')}<b>This file can’t be played</b>
      <div>The file may be damaged or still downloading (${esc((item?.ext || '').toUpperCase())}).</div>
      <button class="btn btn-outline" id="player-err-reveal">${icon('folder')}Show in folder</button></div>`;
    $('#player-err-reveal').addEventListener('click', () => item && api.revealItem(item.id));
    const sw = $('#player-err-sw');
    if (sw) {
      sw.addEventListener('click', async () => {
        sw.disabled = true;
        await saveSetting({ hardwareDecode: false });
        await api.relaunch();
      });
    }
  }

  async function openPlayer(item, { details = false, queue = null, bar = false, at = null } = {}) {
    closeMenu();
    if (queue) setQueue(queue, item.id);
    else if (!player.queue || !player.queue.ids.includes(item.id)) setQueue({ ids: [item.id], label: 'Library' }, item.id);
    player.queue.added = player.queue.added.filter((i) => i !== item.id);
    const mini = isMini() ? player.keepMini || bar : bar && $('#player').hidden;
    player.keepMini = false;
    if (player.el) {
      savePosition();
      teardownMedia();
    }
    const token = ++player.token;
    player.item = item;
    player.details = null;
    if (queue) player.showVideo = false;
    player.compat = false;
    player.reencode = false;
    player.resumed = false;
    player.offset = 0;
    player.seekTarget = null;
    player.duration = item.duration || 0;
    player.autoplay = !details;
    hideEnd();
    $('#pm-title').textContent = item.title;
    $('#pm-sub').textContent = item.uploader || siteName(item.extractor, item.url) || '';
    $('#player-title').textContent = item.title;
    $('#player-sub').textContent = [item.uploader || siteName(item.extractor, item.url), fmtDuration(item.duration), resLabel(item.tech?.height)]
      .filter(Boolean)
      .join(' · ');
    for (const f of ['#player-fav', '#pm-fav']) $(f).classList.toggle('on', !!item.favorite);
    $('#pc-marks').innerHTML = '';
    $('#pc-chapter').textContent = '';
    $('#player-resume').hidden = true;

    const media = $('#player-media');
    // A music video started as music shows its cover, like a song. One button switches to the picture.
    const canSwitch = item.type !== 'audio' && !!item.music;
    const isAudio = item.type === 'audio' || (canSwitch && !!player.queue.cover && !player.showVideo);
    player.isAudio = isAudio;
    $('#player').classList.toggle('is-audio', isAudio);
    const sw = $('#player-cover');
    sw.hidden = !canSwitch;
    setIcon(sw, isAudio ? 'film' : 'music');
    $('b', sw).textContent = isAudio ? 'Show video' : 'Show cover';
    syncShell();
    media.innerHTML = isAudio
      ? `<div class="audio-stage">${item.thumbUrl ? `<div class="audio-bg" style="background-image:url('${esc(item.thumbUrl)}')"></div>` : ''}
          <div class="cover">${icon('music')}${item.thumbUrl ? `<img src="${esc(item.thumbUrl)}" alt="">` : ''}</div>
          <div class="audio-meta"><div class="t">${esc(item.title)}</div><div class="s">${esc(item.uploader || siteName(item.extractor, item.url) || '')}</div></div>
          <audio preload="auto"></audio></div>`
      : `<video preload="auto" playsinline ${item.thumbUrl ? `poster="${esc(item.thumbUrl)}"` : ''}></video>`;
    const el = $(isAudio ? 'audio' : 'video', media);
    player.el = el;
    el.volume = Number(store.get('volume', 1));
    el.muted = store.get('muted', '0') === '1';
    el.defaultPlaybackRate = el.playbackRate = Number(store.get('speed', 1)) || 1;
    $('#pc-pip').hidden = isAudio || !document.pictureInPictureEnabled;
    wireMedia(el, item, isAudio);

    setMini(!!mini);
    if (!mini) api.setTitleBarOverlay({ color: '#000000', symbolColor: '#d4d6dd' }).catch(() => {});
    $('#player').hidden = false;
    setSpinner(true);
    showChrome();
    syncControls();
    if (details) player.tab = 'details';
    setInfoOpen(details || store.get('infoOpen', '0') === '1', false);
    syncQueue();
    markPlaying();
    api.updateItem(item.id, { lastPlayedAt: Date.now() });
    item.lastPlayedAt = Date.now();
    updateMediaSession(item);

    let prep = null;
    try {
      prep = api.prepareMedia ? await api.prepareMedia(item.id) : null;
    } catch {
      prep = null;
    }
    if (token !== player.token) return;
    if (prep?.duration) player.duration = prep.duration;
    player.streamUrl = prep?.streamUrl || '';
    player.canConvert = !!prep?.canConvert;

    const pos = item.position || 0;
    const d = player.duration;
    player.resumeAt = at != null ? at : !isShortSong() && state.settings.resumePlayback && !item.watched && pos > 5 && (!d || pos < d - 10) ? pos : 0;
    if (prep && !prep.direct && prep.canConvert) {
      startCompat(player.resumeAt);
    } else {
      el.src = item.fileUrl;
      if (player.autoplay) el.play().catch(() => {});
    }
    if (player.resumeAt && at == null) showResume(player.resumeAt);
  }

  /** Songs start from the beginning. Long mixes and podcasts keep their place. */
  const isShortSong = () => !!player.isAudio && curDur() > 0 && curDur() < 900;
  /** The bar for songs sits below everything else instead of floating over it. */
  function syncShell() {
    document.body.classList.toggle('has-songbar', isMini() && !!player.isAudio && !!player.item);
  }
  $('#player-cover').addEventListener('click', () => {
    if (!player.item) return;
    const at = curTime();
    if (player.isAudio) player.showVideo = true;
    else {
      player.showVideo = false;
      player.queue.cover = true;
    }
    openPlayer(player.item, { at });
  });

  function wireMedia(el, item, isAudio) {
    el.addEventListener('loadedmetadata', () => {
      if (player.el !== el) return;
      // A video whose picture Chromium can't decode loads with no frames: convert it instead.
      if (!player.compat && !isAudio && el.videoWidth === 0 && player.canConvert && item.tech?.width) {
        startCompat(player.resumeAt || 0);
        return;
      }
      if (!player.compat && player.resumeAt && !player.resumed) {
        player.resumed = true;
        el.currentTime = player.resumeAt;
      }
      syncControls();
      renderChapterMarks();
    });
    el.addEventListener('timeupdate', () => {
      if (player.el !== el) return;
      if (player.seekTarget != null && el.currentTime > 0) player.seekTarget = null;
      syncTime();
      const now = Date.now();
      if (now - player.lastSave > 5000) {
        player.lastSave = now;
        savePosition();
      }
    });
    el.addEventListener('progress', syncTime);
    el.addEventListener('waiting', () => setSpinner(true));
    for (const ev of ['playing', 'canplay', 'seeked', 'pause']) el.addEventListener(ev, () => setSpinner(false));
    el.addEventListener('playing', () => {
      player.seekTarget = null;
      $('#player').classList.remove('is-paused');
      document.body.classList.add('is-playing');
    });
    el.addEventListener('play', () => {
      hideEnd();
      syncControls();
      poke();
      if ('mediaSession' in navigator) navigator.mediaSession.playbackState = 'playing';
    });
    el.addEventListener('pause', () => {
      syncControls();
      showChrome();
      savePosition();
      document.body.classList.remove('is-playing');
      $('#player').classList.toggle('is-paused', !el.ended);
      if ('mediaSession' in navigator) navigator.mediaSession.playbackState = 'paused';
    });
    el.addEventListener('ratechange', syncControls);
    el.addEventListener('volumechange', () => {
      store.set('volume', el.volume);
      store.set('muted', el.muted ? '1' : '0');
      syncControls();
    });
    el.addEventListener('ended', () => {
      if (player.el !== el) return;
      savePosition(true);
      showEnd();
    });
    el.addEventListener('error', () => {
      if (player.el !== el || !el.getAttribute('src')) return;
      console.warn('[player] media error', player.compat ? 'stream' : 'direct', el.error?.code, el.error?.message);
      if (player.compat && !player.reencode && !isAudio) {
        // The copied video stream was rejected too: re-encode it.
        player.reencode = true;
        startCompat(player.offset);
      } else if (!player.compat && player.canConvert && player.streamUrl) {
        startCompat(curTime() || player.resumeAt || 0);
      } else showPlayError(el.error?.code === 3);
    });
  }

  function teardownMedia() {
    const el = player.el;
    if (!el) return;
    el.pause();
    el.removeAttribute('src');
    el.load();
    if (player.compat && api.stopStream) api.stopStream().catch(() => {});
    player.el = null;
    clearTimeout(player.endTimer);
    clearInterval(player.endTick);
    resetPreview();
  }

  /* ---- resume chip ---- */
  let resumeTimer;
  function showResume(at) {
    $('#player-resume-text').textContent = `Resumed at ${fmtClock(at)}`;
    const box = $('#player-resume');
    box.hidden = false;
    box.classList.remove('out');
    clearTimeout(resumeTimer);
    resumeTimer = setTimeout(() => {
      box.classList.add('out');
      setTimeout(() => (box.hidden = true), 300);
    }, 6000);
  }
  $('#player-restart').addEventListener('click', () => {
    $('#player-resume').hidden = true;
    seekTo(0, { play: true });
    osd('Playing from the start');
  });

  /* ---- buffering spinner ---- */
  let spinTimer;
  function setSpinner(on) {
    clearTimeout(spinTimer);
    if (on) spinTimer = setTimeout(() => ($('#player-spin').hidden = false), 250);
    else $('#player-spin').hidden = true;
  }

  /* ---- end screen with up next ---- */
  function showEnd() {
    $('#player-resume').hidden = true;
    if (queueOpts.repeat === 'one') return seekTo(0, { play: true });
    const next = neighbor(1);
    const end = $('#player-end');
    const wantsNext = next && (state.settings.autoplayNext || player.queue?.playlistId || player.queue?.cover || player.queue?.added.includes(next.id));
    // Songs and the mini player move straight on; a video shows the countdown.
    if (wantsNext && (isMini() || player.isAudio)) return stepPlayer(1);
    const auto = wantsNext;
    end.innerHTML = `<div class="pe-inner">
      <button class="pe-replay" data-end="replay">${icon('refresh')}<span>Replay</span></button>
      ${next ? `<div class="pe-next">
        <div class="pe-label">${auto ? 'Up next in <b id="pe-count">6</b>' : 'Up next'}</div>
        <button class="pe-card" data-end="next">
          <div class="pe-thumb">${next.thumbUrl ? `<img src="${esc(next.thumbUrl)}" alt="">` : icon(next.type === 'audio' ? 'music' : 'film')}<span>${icon('play')}</span></div>
          <div class="pe-text"><div class="pe-title">${esc(next.title)}</div><div class="pe-sub">${esc([next.uploader, fmtDuration(next.duration)].filter(Boolean).join(' · '))}</div></div>
        </button>
        ${auto ? '<button class="pe-cancel" data-end="cancel">Cancel</button>' : ''}
      </div>` : ''}
    </div>`;
    end.hidden = false;
    showChrome();
    if (auto) {
      let n = 6;
      player.endTick = setInterval(() => {
        n -= 1;
        const c = $('#pe-count');
        if (c) c.textContent = String(n);
        if (n <= 0) {
          clearInterval(player.endTick);
          stepPlayer(1);
        }
      }, 1000);
    }
  }
  function hideEnd() {
    clearInterval(player.endTick);
    $('#player-end').hidden = true;
  }
  $('#player-end').addEventListener('click', (e) => {
    const b = e.target.closest('[data-end]');
    if (!b) return;
    const act = b.dataset.end;
    if (act === 'replay') seekTo(0, { play: true });
    else if (act === 'next') stepPlayer(1);
    else if (act === 'cancel') {
      clearInterval(player.endTick);
      b.remove();
      const l = $('.pe-label', $('#player-end'));
      if (l) l.textContent = 'Up next';
    }
  });

  /* ---- system media controls (keyboard media keys, Windows/macOS overlays) ---- */
  function updateMediaSession(item) {
    if (!('mediaSession' in navigator)) return;
    try {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: item.title,
        artist: item.uploader || '',
        album: 'Stashr',
        artwork: /^https?:/.test(item.thumbnail || '') ? [{ src: item.thumbnail }] : [],
      });
    } catch {
      /* unsupported */
    }
  }
  if ('mediaSession' in navigator) {
    const ms = navigator.mediaSession;
    const set = (a, fn) => {
      try {
        ms.setActionHandler(a, fn);
      } catch {
        /* unsupported action */
      }
    };
    set('play', () => player.el?.play().catch(() => {}));
    set('pause', () => player.el?.pause());
    set('previoustrack', () => stepPlayer(-1));
    set('nexttrack', () => stepPlayer(1));
    set('seekbackward', () => seekBy(-skipBy()));
    set('seekforward', () => seekBy(skipBy()));
    set('seekto', (d) => d.seekTime != null && seekTo(d.seekTime));
  }

  /* ---- controls ---- */
  function syncControls() {
    const el = player.el;
    if (!el) return;
    setIcon($('#pc-play'), el.paused ? 'play' : 'pause');
    setIcon($('#pm-play'), el.paused ? 'play' : 'pause');
    $('#pc-play').title = el.paused ? 'Play (Space)' : 'Pause (Space)';
    const vol = el.muted ? 0 : el.volume;
    setIcon($('#pc-mute'), vol === 0 ? 'volumeX' : vol < 0.5 ? 'volumeLow' : 'volume');
    $('#pc-volume').value = String(vol);
    $('#pc-volume').style.setProperty('--v', `${vol * 100}%`);
    $('#pc-speed').textContent = el.playbackRate === 1 ? '1×' : `${el.playbackRate}×`;
    $('#pc-speed').classList.toggle('on', el.playbackRate !== 1);
    setIcon($('#pc-full'), document.fullscreenElement ? 'minimize' : 'maximize');
    syncTime();
  }

  function syncTime() {
    const el = player.el;
    if (!el || player.seeking) return;
    const d = curDur();
    const t = Math.min(curTime(), d || Infinity);
    $('#pc-cur').textContent = fmtClock(t);
    $('#pc-dur').textContent = fmtClock(d);
    const pct = d ? (t / d) * 100 : 0;
    $('#pc-fill').style.width = `${pct}%`;
    $('#pc-knob').style.left = `${pct}%`;
    $('#pm-fill').style.width = `${pct}%`;
    let buf = 0;
    const local = el.currentTime || 0;
    for (let i = 0; i < el.buffered.length; i++) if (el.buffered.start(i) <= local + 0.5) buf = Math.max(buf, el.buffered.end(i));
    if (player.compat) buf += player.offset;
    $('#pc-buffer').style.width = `${d ? Math.min(100, (buf / d) * 100) : 0}%`;
    const ch = currentChapter(t);
    $('#pc-chapter').textContent = ch ? ch.title : '';
    if ('mediaSession' in navigator && d && navigator.mediaSession.setPositionState) {
      try {
        navigator.mediaSession.setPositionState({ duration: d, position: Math.min(t, d), playbackRate: el.playbackRate || 1 });
      } catch {
        /* ignore */
      }
    }
  }

  function chapters() {
    const c = player.details?.meta?.chapters || player.item?.meta?.chapters || [];
    return c.length > 1 ? c : [];
  }
  function currentChapter(t) {
    let cur = null;
    for (const ch of chapters()) if (ch.start <= t + 0.25) cur = ch;
    return cur;
  }
  function renderChapterMarks() {
    const d = curDur();
    $('#pc-marks').innerHTML = d
      ? chapters()
          .filter((c) => c.start > 0)
          .map((c) => `<i style="left:${(c.start / d) * 100}%"></i>`)
          .join('')
      : '';
  }

  function togglePlay() {
    const el = player.el;
    if (!el) return;
    if (el.ended || !$('#player-end').hidden) return seekTo(0, { play: true });
    if (el.paused) el.play().catch(() => {});
    else el.pause();
    flash(el.paused ? 'pause' : 'play');
  }
  function flash(name) {
    const f = $('#player-flash');
    f.innerHTML = icon(name);
    f.classList.remove('show');
    void f.offsetWidth;
    f.classList.add('show');
  }

  // Skipping shows a ripple on that side; repeated taps add up (10, 20, 30 seconds…).
  const skipState = { dir: 0, total: 0, timer: null };
  function seekBy(sec) {
    if (!player.el || !curDur()) return;
    const dir = Math.sign(sec);
    if (skipState.dir !== dir) skipState.total = 0;
    skipState.dir = dir;
    skipState.total += Math.abs(sec);
    const box = $(dir < 0 ? '#player-skip-l' : '#player-skip-r');
    $(dir < 0 ? '#player-skip-r' : '#player-skip-l').classList.remove('show');
    $('b', box).textContent = `${skipState.total} seconds`;
    box.classList.remove('show');
    void box.offsetWidth;
    box.classList.add('show');
    clearTimeout(skipState.timer);
    skipState.timer = setTimeout(() => {
      box.classList.remove('show');
      skipState.total = 0;
      skipState.dir = 0;
    }, 700);
    if (player.compat) {
      // Restarting the conversion stream on every tap would stutter: wait for the taps to stop.
      player.pendingSeek = (player.pendingSeek ?? curTime()) + sec;
      player.seekTarget = Math.min(Math.max(0, player.pendingSeek), curDur());
      syncTime();
      clearTimeout(player.compatSeek);
      player.compatSeek = setTimeout(() => {
        const t = player.pendingSeek;
        player.pendingSeek = null;
        seekTo(t);
      }, 450);
    } else seekTo(curTime() + sec);
    showChrome();
    poke();
  }
  function toggleFullscreen() {
    if (document.fullscreenElement) document.exitFullscreen();
    else $('#player').requestFullscreen().catch(() => {});
  }
  document.addEventListener('fullscreenchange', () => {
    $('#player').classList.toggle('is-full', !!document.fullscreenElement);
    syncControls();
  });

  // Click the picture to play or pause. Double-click the left or right side to skip 10 seconds,
  // the middle to go full screen.
  $('#player-media').addEventListener('click', (e) => {
    if (e.target.closest('button, a, .player-error')) return;
    if (isMini()) return setMini(false);
    togglePlay();
  });
  $('#player-media').addEventListener('dblclick', (e) => {
    if (e.target.closest('button, a, .player-error') || player.isAudio || isMini()) return;
    const r = $('#player-media').getBoundingClientRect();
    const x = (e.clientX - r.left) / r.width;
    if (x < 0.3 || x > 0.7) {
      togglePlay(); // undo the single click's toggle
      seekBy(x < 0.3 ? -skipBy() : skipBy());
    } else {
      togglePlay();
      toggleFullscreen();
    }
  });
  $('#player-main').addEventListener(
    'wheel',
    (e) => {
      const el = player.el;
      if (!el || isMini() || e.target.closest('.pc-pop, .player-end')) return;
      e.preventDefault();
      el.muted = false;
      el.volume = Math.min(1, Math.max(0, el.volume + (e.deltaY < 0 ? 0.05 : -0.05)));
      osd(`Volume ${Math.round(el.volume * 100)}%`);
      poke();
    },
    { passive: false }
  );

  // Controls fade away while a video plays and the mouse is still.
  function showChrome() {
    $('#player').classList.remove('idle');
  }
  function poke() {
    showChrome();
    if (isMini()) return;
    clearTimeout(player.idle);
    player.idle = setTimeout(() => {
      const el = player.el;
      if (el && !el.paused && !player.isAudio && !player.seeking && !$('#pc').matches(':hover') && $('#pc-speed-menu').hidden) {
        $('#player').classList.add('idle');
      }
    }, 2600);
  }
  $('#player-main').addEventListener('mousemove', poke);
  $('#player-main').addEventListener('mouseleave', () => player.el && !player.el.paused && poke());

  /* ---- seek bar with frame preview ---- */
  const seekEl = $('#pc-seek');
  // Hover previews are small frames grabbed by ffmpeg, cached per slice of the timeline.
  const preview = { cache: new Map(), busy: false, want: null, id: null, shown: null };
  function resetPreview() {
    preview.cache = new Map();
    preview.busy = false;
    preview.want = null;
    preview.id = null;
    preview.shown = null;
  }
  function previewFrame(t) {
    const item = player.item;
    const img = $('#pc-thumb');
    const usable = item && item.type !== 'audio' && api.previewFrame;
    img.hidden = !usable;
    if (!usable) return;
    if (preview.id !== item.id) {
      resetPreview();
      preview.id = item.id;
    }
    const step = Math.max(2, curDur() / 150);
    const key = Math.round(t / step);
    const show = (src) => {
      if (src && preview.shown !== src) {
        img.src = src;
        preview.shown = src;
      }
      img.classList.toggle('ready', !!src);
    };
    if (preview.cache.has(key)) return show(preview.cache.get(key));
    // Keep the nearest cached frame up while the exact one loads.
    let near = null;
    for (let d = 1; d < 6 && !near; d++) near = preview.cache.get(key - d) || preview.cache.get(key + d);
    if (near) show(near);
    preview.want = key;
    if (preview.busy) return;
    const fetchNext = async () => {
      const k = preview.want;
      preview.want = null;
      preview.busy = true;
      const id = preview.id;
      let src = null;
      try {
        src = await api.previewFrame(id, k * step);
      } catch {
        src = null;
      }
      preview.busy = false;
      if (preview.id !== id) return;
      preview.cache.set(k, src);
      if (preview.want == null || preview.want === k) {
        if (!$('#pc-tip').hidden) show(src);
      }
      if (preview.want != null && !preview.cache.has(preview.want)) fetchNext();
      else if (preview.want != null) show(preview.cache.get(preview.want));
    };
    fetchNext();
  }

  const seekTime = (e) => {
    const r = seekEl.getBoundingClientRect();
    const d = curDur();
    return { t: Math.min(1, Math.max(0, (e.clientX - r.left) / r.width)) * d, x: e.clientX - r.left, w: r.width, d };
  };
  function showTip(e) {
    const { t, x, w, d } = seekTime(e);
    if (!d) return;
    const tip = $('#pc-tip');
    const ch = currentChapter(t);
    $('#pc-tip-ch').textContent = ch ? ch.title : '';
    $('#pc-tip-ch').hidden = !ch;
    $('#pc-tip-t').textContent = fmtClock(t);
    tip.hidden = false;
    previewFrame(t);
    const half = tip.offsetWidth / 2;
    tip.style.left = `${Math.min(w - half, Math.max(half, x))}px`;
    $('#pc-hover').style.width = `${(t / d) * 100}%`;
  }
  seekEl.addEventListener('mousemove', showTip);
  seekEl.addEventListener('mouseleave', () => {
    if (player.seeking) return;
    $('#pc-tip').hidden = true;
    $('#pc-hover').style.width = '0';
  });
  seekEl.addEventListener('pointerdown', (e) => {
    if (!curDur() || e.button !== 0) return;
    player.seeking = true;
    seekEl.setPointerCapture(e.pointerId);
    seekEl.classList.add('drag');
    const move = (ev) => {
      const { t, d } = seekTime(ev);
      $('#pc-fill').style.width = `${(t / d) * 100}%`;
      $('#pc-knob').style.left = `${(t / d) * 100}%`;
      $('#pc-cur').textContent = fmtClock(t);
      player.pending = t;
      showTip(ev);
    };
    move(e);
    const up = () => {
      seekEl.removeEventListener('pointermove', move);
      seekEl.removeEventListener('pointerup', up);
      seekEl.removeEventListener('pointercancel', up);
      seekEl.classList.remove('drag');
      player.seeking = false;
      $('#pc-tip').hidden = !seekEl.matches(':hover');
      if (player.el && player.pending != null) seekTo(player.pending);
      player.pending = null;
      syncTime();
    };
    seekEl.addEventListener('pointermove', move);
    seekEl.addEventListener('pointerup', up);
    seekEl.addEventListener('pointercancel', up);
  });

  $('#pc-play').addEventListener('click', togglePlay);
  $('#pc-back').addEventListener('click', () => seekBy(-skipBy()));
  $('#pc-fwd').addEventListener('click', () => seekBy(skipBy()));
  $('#pc-mute').addEventListener('click', () => {
    const el = player.el;
    if (!el) return;
    if (el.muted || el.volume === 0) {
      el.muted = false;
      if (el.volume === 0) el.volume = 0.6;
    } else el.muted = true;
  });
  $('#pc-volume').addEventListener('input', (e) => {
    const el = player.el;
    if (!el) return;
    el.volume = Number(e.target.value);
    el.muted = el.volume === 0;
  });
  // Speed menu lives inside the player so it also works in full screen.
  const speedMenu = $('#pc-speed-menu');
  function setSpeed(s) {
    if (!player.el) return;
    player.el.playbackRate = s;
    player.el.defaultPlaybackRate = s;
    store.set('speed', s);
    osd(s === 1 ? 'Normal speed' : `Speed ${s}×`);
  }
  $('#pc-speed').addEventListener('click', (e) => {
    e.stopPropagation();
    const el = player.el;
    if (!el) return;
    if (!speedMenu.hidden) return (speedMenu.hidden = true);
    speedMenu.innerHTML =
      '<div class="pc-pop-h">Playback speed</div>' +
      SPEEDS.map((s) => `<button data-speed="${s}" class="${el.playbackRate === s ? 'on' : ''}">${icon('check')}${s === 1 ? 'Normal' : `${s}×`}</button>`).join('');
    speedMenu.hidden = false;
  });
  speedMenu.addEventListener('click', (e) => {
    const b = e.target.closest('[data-speed]');
    if (!b) return;
    setSpeed(Number(b.dataset.speed));
    speedMenu.hidden = true;
  });
  document.addEventListener('click', (e) => {
    if (!speedMenu.hidden && !e.target.closest('#pc-speed-menu')) speedMenu.hidden = true;
  });
  let osdTimer;
  function osd(text) {
    const o = $('#player-osd');
    o.textContent = text;
    o.classList.add('show');
    clearTimeout(osdTimer);
    osdTimer = setTimeout(() => o.classList.remove('show'), 1200);
  }
  $('#pc-pip').addEventListener('click', async () => {
    try {
      if (document.pictureInPictureElement) await document.exitPictureInPicture();
      else if (player.el && player.el.requestPictureInPicture) await player.el.requestPictureInPicture();
    } catch {
      /* not available */
    }
  });
  $('#pc-full').addEventListener('click', toggleFullscreen);

  /* ---- details panel ---- */
  function setInfoOpen(open, remember = true) {
    $('#player-info').hidden = !open;
    $('#player').classList.toggle('info-open', open);
    $('#player-info-btn').classList.toggle('on', open);
    if (remember) store.set('infoOpen', open ? '1' : '0');
    if (!open) return;
    $$('.pi-tab').forEach((b) => b.classList.toggle('on', b.dataset.tab === player.tab));
    $('#pi-refresh').hidden = player.tab === 'queue' || !player.item?.url;
    if (player.tab === 'queue') renderQueuePanel();
    else loadDetails();
  }

  function showTab(tab) {
    const same = player.tab === tab && !$('#player-info').hidden;
    player.tab = tab;
    setInfoOpen(!same);
  }
  $$('.pi-tab').forEach((b) =>
    b.addEventListener('click', () => {
      player.tab = b.dataset.tab;
      setInfoOpen(true);
    })
  );

  async function loadDetails(refresh = false) {
    const item = player.item;
    if (!item) return;
    const body = $('#pi-body');
    if (!player.details || refresh) {
      renderDetails(item, player.details, true);
      let res = null;
      try {
        res = api.itemDetails ? await api.itemDetails(item.id, refresh) : null;
      } catch (err) {
        res = { error: cleanErr(err) };
      }
      if (player.item !== item || player.tab === 'queue') return;
      player.details = res || { meta: item.meta || null, tech: item.tech || null };
      if (player.details.meta) item.meta = player.details.meta;
      if (player.details.tech) item.tech = player.details.tech;
      renderChapterMarks();
    }
    renderDetails(item, player.details, false);
    body.scrollTop = refresh ? body.scrollTop : 0;
  }

  function linkify(text) {
    return esc(text)
      .replace(/\bhttps?:\/\/[^\s<]+[^\s<.,;:!?)\]'"]/g, (u) => `<a href="#" data-ext="${u}">${u.replace(/^https?:\/\/(www\.)?/, '')}</a>`)
      .replace(/(^|[\s(])((?:\d{1,2}:)?\d{1,2}:\d{2})(?=[\s).,]|$)/gm, (m, pre, ts) => {
        const sec = ts.split(':').reduce((a, n) => a * 60 + Number(n), 0);
        return `${pre}<a href="#" data-seek="${sec}">${ts}</a>`;
      });
  }

  function renderDetails(item, det, loading) {
    const meta = det?.meta || item.meta || null;
    const tech = det?.tech || item.tech || null;
    const stat = (ic, v) => (v ? `<span class="pi-stat">${icon(ic)}${esc(v)}</span>` : '');
    const date = meta?.uploadDate ? new Date(`${meta.uploadDate}T12:00:00`).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' }) : '';
    const stats = meta
      ? [stat('eye', meta.viewCount != null ? `${compact.format(meta.viewCount)} views` : ''), stat('thumbUp', meta.likeCount != null ? compact.format(meta.likeCount) : ''), stat('calendar', date)].join('')
      : '';
    const channel = meta?.channel || item.uploader || '';
    const res = tech?.height ? `${tech.width}×${tech.height}${resLabel(tech.height) ? ` (${resLabel(tech.height)})` : ''}` : '';
    const rows = [
      ['Format', [(item.ext || '').toUpperCase(), item.type === 'audio' ? 'Audio' : 'Video'].filter(Boolean).join(' · ')],
      ['Resolution', res],
      ['Frame rate', tech?.fps ? `${tech.fps} fps` : ''],
      ['Codecs', [tech?.vcodec, tech?.acodec].filter(Boolean).join(' + ').toUpperCase()],
      ['Bitrate', tech?.bitrate ? `${tech.bitrate.toLocaleString()} kb/s` : ''],
      ['Size', fmtBytes(item.size)],
      ['Length', item.duration ? fmtClock(item.duration) : ''],
      ['Added', new Date(item.addedAt).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })],
    ].filter(([, v]) => v);
    const chs = (meta?.chapters || []).length > 1 ? meta.chapters : [];
    let descBlock;
    if (meta?.description) {
      descBlock = `<div class="pi-desc" id="pi-desc">${linkify(meta.description)}</div>
        ${meta.description.length > 400 || meta.description.split('\n').length > 8 ? '<button class="pi-more" id="pi-more">Show more</button>' : ''}`;
    } else if (loading) {
      descBlock = '<div class="pi-skel"><i></i><i></i><i></i></div>';
    } else if (!item.url) {
      descBlock = '<p class="pi-empty">This file was added from your folder, so there’s no online description.</p>';
    } else if (!navigator.onLine) {
      descBlock = `<p class="pi-empty">${icon('wifiOff')}You’re offline. The description will be saved the next time you open this online.</p>`;
    } else if (meta) {
      descBlock = '<p class="pi-empty">No description.</p>';
    } else {
      descBlock = `<p class="pi-empty">${esc(det?.error || 'Couldn’t load the description.')}</p>`;
    }
    $('#pi-refresh').hidden = !item.url;
    $('#pi-body').innerHTML = `
      <h2 class="pi-title">${esc(item.title)}</h2>
      ${channel ? `<div class="pi-channel">${icon('user')}<span>${esc(channel)}</span>${meta?.followers ? `<em>${compact.format(meta.followers)} subscribers</em>` : ''}</div>` : ''}
      ${stats ? `<div class="pi-stats">${stats}</div>` : ''}
      <section class="pi-sec"><h4>Description</h4>${descBlock}</section>
      ${chs.length ? `<section class="pi-sec"><h4>Chapters</h4><div class="pi-chapters">${chs
        .map((c) => `<button data-seek="${c.start}"><span>${fmtClock(c.start)}</span>${esc(c.title)}</button>`)
        .join('')}</div></section>` : ''}
      ${meta?.tags?.length ? `<section class="pi-sec"><h4>Tags</h4><div class="pi-tags">${meta.tags.slice(0, 20).map((t) => `<span>${esc(t)}</span>`).join('')}</div></section>` : ''}
      <section class="pi-sec"><h4>File</h4><dl class="pi-file">${rows.map(([k, v]) => `<dt>${k}</dt><dd>${esc(v)}</dd>`).join('')}</dl>
        <div class="pi-path" title="${esc(item.filePath)}">${esc(item.filePath)}</div>
        <div class="pi-actions">
          <button class="btn btn-outline sm" data-act="reveal">${icon('folder')}Show in folder</button>
          ${item.url ? `<button class="btn btn-ghost sm" data-act="page">${icon('globe')}Original page</button>` : ''}
        </div>
      </section>`;
  }

  $('#pi-body').addEventListener('click', (e) => {
    const a = e.target.closest('a, button');
    if (!a || !player.item) return;
    if (a.dataset.qx) dropFromQueue([a.dataset.qx]);
    else if (a.dataset.qclear != null) dropFromQueue([...player.queue.added]);
    else if (a.dataset.q) {
      const it = byId(a.dataset.q);
      if (it && it.id !== player.item.id) {
        savePosition();
        openPlayer(it);
      }
    } else if (a.dataset.ext) {
      e.preventDefault();
      api.openExternal(a.dataset.ext);
    } else if (a.dataset.seek != null) {
      e.preventDefault();
      if (player.el) seekTo(Number(a.dataset.seek), { play: true });
    } else if (a.id === 'pi-more') {
      const d = $('#pi-desc');
      d.classList.toggle('open');
      a.textContent = d.classList.contains('open') ? 'Show less' : 'Show more';
    } else if (a.dataset.act === 'reveal') api.revealItem(player.item.id);
    else if (a.dataset.act === 'page') api.openExternal(player.item.url);
  });
  $('#player-info-btn').addEventListener('click', () => showTab('details'));
  $('#player-queue-btn').addEventListener('click', () => showTab('queue'));
  $('#pi-close').addEventListener('click', () => setInfoOpen(false));
  $('#pi-refresh').addEventListener('click', async () => {
    const b = $('#pi-refresh');
    b.classList.add('spin');
    await loadDetails(true);
    b.classList.remove('spin');
  });

  function savePosition(ended = false) {
    const { item, el } = player;
    const d = curDur();
    if (!item || !el || !d) return;
    const t = curTime();
    if (!ended && t < 1 && !item.position) return;
    const done = ended || t / d > 0.95 || d - t < 15;
    if (!done && isShortSong()) return;
    const patch = done ? { watched: true, position: 0 } : { position: Math.floor(t) };
    if (done && !item.watched) {
      item.watched = true;
      item.position = 0;
      api.updateItem(item.id, patch);
    } else if (!done) {
      item.position = patch.position;
      api.updateItem(item.id, patch);
    }
  }

  /* ---- mini player: the same player, shrunk into the corner ---- */
  const isMini = () => $('#player').classList.contains('mini');
  const skipBy = () => state.settings?.skipSeconds || 10;
  function setMini(on) {
    if (isMini() === on) return;
    if (on && document.fullscreenElement) document.exitFullscreen().catch(() => {});
    $('#player').classList.toggle('mini', on);
    $('#player').classList.remove('idle');
    document.body.classList.toggle('has-mini', on);
    syncShell();
    if (on) {
      speedMenu.hidden = true;
      applyAppearance();
      if (state.view === 'library') renderLibrary();
    } else {
      api.setTitleBarOverlay({ color: '#000000', symbolColor: '#d4d6dd' }).catch(() => {});
      poke();
    }
    markPlaying();
  }
  /** Back / Esc: keep playing in the corner if something is playing, otherwise close. */
  function leavePlayer() {
    if ($('#player').hidden || isMini()) return;
    const el = player.el;
    if (state.settings.miniPlayer !== false && el && !el.paused && !el.ended && !el.error) setMini(true);
    else closePlayer();
  }
  function markPlaying() {
    const id = $('#player').hidden ? null : player.item?.id;
    $$('.pl-row').forEach((r) => r.classList.toggle('now', r.dataset.id === id));
    if (id == null) document.body.classList.remove('is-playing');
  }
  $('#pm-open').addEventListener('click', () => setMini(false));
  $('.pm-text').addEventListener('click', () => setMini(false));
  $('#pm-fav').addEventListener('click', () => player.item && toggleFavorite(player.item));
  $('#pm-queue').addEventListener('click', () => {
    setMini(false);
    player.tab = 'queue';
    setInfoOpen(true, false);
  });
  $('#pm-play').addEventListener('click', togglePlay);
  $('#pm-next').addEventListener('click', () => stepPlayer(1));
  $('#pm-close').addEventListener('click', closePlayer);
  $('#pc-shuffle').addEventListener('click', () => setShuffle(!queueOpts.shuffle));
  $('#pc-repeat').addEventListener('click', cycleRepeat);
  $('#player-add').addEventListener('click', (e) => player.item && addToMenu(e.currentTarget, [player.item.id]));

  function closePlayer() {
    if ($('#player').hidden) return;
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    if (document.pictureInPictureElement) document.exitPictureInPicture().catch(() => {});
    savePosition();
    clearTimeout(player.idle);
    player.token += 1;
    teardownMedia();
    hideEnd();
    setSpinner(false);
    $('#player-media').innerHTML = '';
    if ('mediaSession' in navigator) navigator.mediaSession.metadata = null;
    $('#player').hidden = true;
    $('#player').classList.remove('idle', 'mini');
    document.body.classList.remove('has-mini', 'has-songbar');
    player.item = null;
    player.el = null;
    player.details = null;
    player.queue = null;
    markPlaying();
    applyAppearance();
    if (state.view === 'library') renderLibrary();
  }

  function stepPlayer(dir) {
    if (!player.item) return;
    const next = neighbor(dir);
    if (!next) return;
    savePosition();
    player.keepMini = isMini();
    openPlayer(next);
  }

  $('#player-close').addEventListener('click', leavePlayer);
  $('#player-stop').addEventListener('click', closePlayer);
  $('#player-prev').addEventListener('click', () => stepPlayer(-1));
  $('#player-next').addEventListener('click', () => stepPlayer(1));
  $('#player-fav').addEventListener('click', () => player.item && toggleFavorite(player.item));
  $('#player-reveal').addEventListener('click', () => player.item && api.revealItem(player.item.id));
  document.addEventListener('keydown', (e) => {
    if ($('#player').hidden || isMini() || pal.open || $('.dialog-backdrop:not([hidden])') || e.target.closest?.('input:not([type=range]), textarea')) return;
    if (e.ctrlKey || e.metaKey || e.altKey) return;
    const el = player.el;
    const k = e.key.toLowerCase();
    const handled = () => {
      e.preventDefault();
      poke();
    };
    if (e.key === 'Escape') {
      if (!speedMenu.hidden) return (speedMenu.hidden = true);
      if (document.fullscreenElement) document.exitFullscreen();
      else if (!$('#menu').hidden) closeMenu();
      else leavePlayer();
    } else if (!el) {
      /* nothing playing */
    } else if (e.key === ' ' || k === 'k') {
      handled();
      togglePlay();
    } else if (e.key === 'ArrowRight') {
      handled();
      seekBy(e.shiftKey ? 30 : 5);
    } else if (e.key === 'ArrowLeft') {
      handled();
      seekBy(e.shiftKey ? -30 : -5);
    } else if (k === 'l') {
      handled();
      seekBy(skipBy());
    } else if (k === 'j') {
      handled();
      seekBy(-skipBy());
    } else if (e.key === 'ArrowUp') {
      handled();
      el.muted = false;
      el.volume = Math.min(1, el.volume + 0.05);
      osd(`Volume ${Math.round(el.volume * 100)}%`);
    } else if (e.key === 'ArrowDown') {
      handled();
      el.volume = Math.max(0, el.volume - 0.05);
      osd(`Volume ${Math.round(el.volume * 100)}%`);
    } else if (k === 'm') el.muted = !el.muted;
    else if (k === 'f') toggleFullscreen();
    else if (k === 'i') showTab('details');
    else if (k === 'q') showTab('queue');
    else if (k === 's') setShuffle(!queueOpts.shuffle);
    else if (k === 'r') cycleRepeat();
    else if (k === 'n') stepPlayer(1);
    else if (k === 'p') stepPlayer(-1);
    else if (e.key === '>' || e.key === '<') {
      const i = SPEEDS.indexOf(el.playbackRate);
      const next = SPEEDS[Math.min(SPEEDS.length - 1, Math.max(0, (i < 0 ? 2 : i) + (e.key === '>' ? 1 : -1)))];
      setSpeed(next);
    } else if (/^[0-9]$/.test(e.key) && curDur()) seekTo((Number(e.key) / 10) * curDur());
    else if (e.key === 'Home') seekTo(0);
    else if (e.key === 'End') seekTo(curDur());
    else if ((e.key === '.' || e.key === ',') && el.paused && !player.compat) {
      handled();
      el.currentTime = Math.max(0, el.currentTime + (e.key === '.' ? 1 : -1) / (player.item?.tech?.fps || 30));
    }
  });
  window.addEventListener('beforeunload', () => savePosition());

  /* ---------------- Online / offline ---------------- */
  function updateNetwork() {
    const offline = !navigator.onLine;
    $('#net-pill').hidden = !offline;
    $('#offline-notice').hidden = !offline;
  }
  window.addEventListener('online', updateNetwork);
  window.addEventListener('offline', updateNetwork);

  /* ================================================================
     Settings
     ================================================================ */
  const ACCENTS = ['#10b981', '#6366f1', '#3b82f6', '#06b6d4', '#84cc16', '#f59e0b', '#f97316', '#ef4444', '#ec4899', '#a855f7'];
  // name, dark background, dark surface, accent that goes with it
  const PALETTES = [
    ['stashr', 'Stashr', '#0e0f13', '#1b1d23', '#10b981'],
    ['oled', 'Pure black', '#000000', '#141416', '#10b981'],
    ['midnight', 'Midnight', '#0b1020', '#182142', '#6d8bff'],
    ['forest', 'Forest', '#0c1410', '#1a2a21', '#84cc16'],
    ['rose', 'Rose', '#160d13', '#2c1a25', '#f472b6'],
    ['sand', 'Sand', '#15120d', '#2a241a', '#f59e0b'],
    ['slate', 'Slate', '#12161c', '#212936', '#38bdf8'],
  ];
  const TEMPLATE_PRESETS = [
    ['Title [id]', '%(title)s [%(id)s].%(ext)s'],
    ['Title', '%(title)s.%(ext)s'],
    ['Channel – Title', '%(uploader)s - %(title)s.%(ext)s'],
    ['Channel folder', '%(uploader)s/%(title)s.%(ext)s'],
    ['Date – Title', '%(upload_date>%Y-%m-%d)s %(title)s.%(ext)s'],
  ];

  const SCHEMA = [
    {
      title: 'Appearance',
      icon: 'palette',
      rows: [
        { key: 'theme', label: 'Theme', type: 'segmented', options: [['system', 'System', 'monitor'], ['light', 'Light', 'sun'], ['dark', 'Dark', 'moon']] },
        { key: 'palette', label: 'Look', desc: 'A full set of colors. You can still pick any accent below.', type: 'palette' },
        { key: 'accent', label: 'Accent color', desc: 'Used for buttons, progress bars and highlights.', type: 'accent' },
        { key: 'density', more: true, label: 'Density', desc: 'Compact fits more on screen.', type: 'segmented', options: [['comfortable', 'Comfortable'], ['compact', 'Compact']] },
        { key: 'corners', more: true, label: 'Corners', type: 'segmented', options: [['sharp', 'Sharp'], ['rounded', 'Rounded'], ['soft', 'Soft']] },
        { key: 'font', more: true, label: 'Text style', type: 'select', options: [['system', 'System'], ['readable', 'Easy to read'], ['serif', 'Serif'], ['mono', 'Monospace']] },
        { key: 'uiScale', more: true, label: 'Interface size', desc: 'Makes everything in the window larger or smaller.', type: 'range', min: 80, max: 140, step: 5, unit: '%' },
        { key: 'reduceMotion', more: true, label: 'Less movement', desc: 'Turns off animations.', type: 'toggle' },
      ],
    },
    {
      title: 'Layout',
      icon: 'panel',
      rows: [
        { key: 'startPage', label: 'Open Stashr on', type: 'segmented', options: [['download', 'Download'], ['library', 'Library'], ['music', 'Music'], ['last', 'Last page']] },
        { key: 'sidebar', label: 'Sidebar', type: 'segmented', options: [['full', 'Full'], ['compact', 'Icons only']] },
        { key: 'libraryView', label: 'Library layout', type: 'segmented', options: [['grid', 'Grid', 'grid'], ['list', 'List', 'list']] },
        { key: 'cardSize', more: true, label: 'Card size', type: 'segmented', options: [['small', 'Small'], ['medium', 'Medium'], ['large', 'Large']] },
        { key: 'showContinue', label: 'Continue watching row', desc: 'Shows what you started at the top of the library.', type: 'toggle' },
        { key: 'showBadges', more: true, label: 'Labels on covers', desc: 'New, Watched and resolution labels.', type: 'toggle' },
        { key: 'showDetails', more: true, label: 'Size and date under titles', type: 'toggle' },
      ],
    },
    {
      title: 'Downloads',
      icon: 'download',
      rows: [
        { key: 'downloadDir', label: 'Save files to', type: 'folder' },
        { key: 'mode', label: 'Default format', type: 'segmented', options: [['video', 'Video', 'film'], ['audio', 'Audio only', 'music']] },
        { key: 'videoQuality', label: 'Video quality', desc: 'Max graphics is the best a video has, up to 4K, with bigger files. Fast is smaller and quicker.', type: 'segmented', options: [['best', 'Max graphics'], ['1080', 'Default (1080p)'], ['720', 'Fast (720p)']] },
        { key: 'autoMusic', label: 'Collect music by itself', desc: 'Songs and music videos go into a Music playlist, which is made with the first one.', type: 'toggle' },
        { key: 'videoContainer', more: true, label: 'Video container', desc: 'MP4 plays everywhere. MKV keeps original quality streams.', type: 'select', options: [['mp4', 'MP4 — most compatible'], ['mkv', 'MKV'], ['webm', 'WebM']] },
        { key: 'audioFormat', label: 'Audio format', type: 'select', options: [['mp3', 'MP3'], ['m4a', 'M4A (AAC)'], ['opus', 'Opus'], ['flac', 'FLAC (lossless container)'], ['wav', 'WAV']] },
        { key: 'audioQuality', more: true, label: 'Audio quality', type: 'select', options: [['0', 'Best'], ['2', 'High'], ['5', 'Medium'], ['7', 'Small files']] },
        { key: 'videoCodec', more: true, label: 'Smaller files', desc: 'Efficient uses AV1/VP9: about half the size at the same quality, and plays perfectly in Stashr. Compatible uses H.264 for very old players and TVs.', type: 'select', options: [['efficient', 'Efficient — smaller files'], ['compatible', 'Compatible — H.264']] },
        { key: 'concurrency', more: true, label: 'Simultaneous downloads', type: 'range', min: 1, max: 6 },
        { key: 'filenameTemplate', more: true, label: 'File name pattern', desc: 'Uses yt-dlp output template fields.', type: 'template' },
      ],
    },
    {
      title: 'Processing',
      icon: 'wand',
      rows: [
        { key: 'embedThumbnail', label: 'Embed thumbnail', desc: 'Adds cover art to video and audio files.', type: 'toggle' },
        { key: 'embedMetadata', more: true, label: 'Embed metadata', desc: 'Title, artist, date and description.', type: 'toggle' },
        { key: 'embedChapters', more: true, label: 'Embed chapters', type: 'toggle' },
        { key: 'subtitles', label: 'Download subtitles', desc: 'Embedded into video files when available.', type: 'toggle' },
        { key: 'subLangs', label: 'Subtitle languages', desc: 'Comma-separated, e.g. en,es,de', type: 'text', placeholder: 'en', show: (s) => s.subtitles },
        { key: 'sponsorblock', label: 'Skip sponsor segments', desc: 'Cuts sponsors, self-promo and reminders using SponsorBlock (YouTube).', type: 'toggle' },
      ],
    },
    {
      title: 'Network',
      icon: 'globe',
      rows: [
        { key: 'rateLimit', more: true, label: 'Speed limit', desc: 'Leave empty for unlimited. Example: 5M or 800K', type: 'text', placeholder: 'Unlimited' },
        { key: 'proxy', more: true, label: 'Proxy', desc: 'Example: socks5://127.0.0.1:1080', type: 'text', placeholder: 'None', wide: true },
        { key: 'cookiesBrowser', label: 'Use cookies from browser', desc: 'Uses your browser’s sign-in. It is the usual fix when YouTube says “confirm you’re not a bot” (common on VPNs) and is needed for age-restricted or members-only videos. Leave off otherwise. Chrome-based browsers may ask for Keychain access, and Safari needs Full Disk Access for Stashr.', type: 'select', options: [['none', 'Don’t use cookies'], ['chrome', 'Chrome'], ['edge', 'Edge'], ['firefox', 'Firefox'], ['brave', 'Brave'], ['opera', 'Opera'], ['vivaldi', 'Vivaldi'], ['safari', 'Safari']] },
      ],
    },
    {
      title: 'Player',
      icon: 'play',
      rows: [
        { key: 'resumePlayback', label: 'Resume where you left off', desc: 'Saves your spot in every video and song, and picks up there next time.', type: 'toggle' },
        { key: 'hardwareDecode', more: true, label: 'Hardware video decoding', desc: 'Uses your graphics card for smooth, low-power playback. Turn off if some videos won’t play.', type: 'toggle' },
        { key: 'autoplayNext', label: 'Autoplay next', desc: 'Starts the next item in your library when one ends. Playlists always continue.', type: 'toggle' },
        { key: 'miniPlayer', label: 'Mini player', desc: 'Keeps playing in the corner when you go back to browsing.', type: 'toggle' },
        { key: 'skipSeconds', more: true, label: 'Skip buttons', type: 'segmented', options: [['5', '5 s'], ['10', '10 s'], ['15', '15 s'], ['30', '30 s']] },
      ],
    },
    {
      title: 'Behavior',
      icon: 'bell',
      rows: [
        { key: 'clipboardWatch', label: 'Detect links in clipboard', desc: 'Offers to fetch a copied link when you switch to Stashr.', type: 'toggle' },
        { key: 'notifications', label: 'Desktop notifications', desc: 'Notify when a download finishes.', type: 'toggle' },
        { key: 'checkAppUpdates', label: 'Tell me about new versions', desc: 'Checks GitHub once a day for a newer Stashr and shows a notice. It installs only when you press Update now.', type: 'toggle' },
      ],
    },
  ];

  function controlHtml(row, s) {
    const v = s[row.key];
    switch (row.type) {
      case 'toggle':
        return `<label class="switch"><input type="checkbox" data-key="${row.key}" ${v ? 'checked' : ''}><span></span></label>`;
      case 'segmented':
        return `<div class="segmented" data-key="${row.key}">${row.options
          .map(([val, label, ic]) => `<button data-value="${val}" class="${String(v) === val ? 'active' : ''}">${ic ? icon(ic) : ''}${label}</button>`)
          .join('')}</div>`;
      case 'select':
        return `<div class="select-wrap"><select data-key="${row.key}">${row.options
          .map(([val, label]) => `<option value="${esc(val)}" ${String(v) === val ? 'selected' : ''}>${esc(label)}</option>`)
          .join('')}</select></div>`;
      case 'range':
        return `<input type="range" data-key="${row.key}" min="${row.min}" max="${row.max}" step="${row.step || 1}" value="${v}" data-unit="${row.unit || ''}" aria-label="${esc(row.label)}"><span class="range-val">${v}${row.unit || ''}</span>`;
      case 'palette':
        return `<div class="looks">${PALETTES.map(
          ([id, name, bg, sf, ac]) => `<button class="look ${v === id ? 'active' : ''}" data-look="${id}" data-look-accent="${ac}" title="${name}"><span style="background:${bg}"><i style="background:${sf}"></i><i style="background:${ac}"></i></span>${name}</button>`
        ).join('')}</div>`;
      case 'text':
        return `<input class="input ${row.wide ? 'wide' : ''}" type="text" data-key="${row.key}" value="${esc(v)}" placeholder="${esc(row.placeholder || '')}" spellcheck="false">`;
      case 'folder':
        return `<span class="path-chip" title="${esc(v)}">${esc(v)}</span>
          <button class="btn btn-sm btn-outline" data-folder="change">Change…</button>
          <button class="icon-btn" data-folder="open" title="Open folder">${icon('folder')}</button>`;
      case 'accent':
        return `<div class="swatches">${ACCENTS.map(
          (c) => `<button class="swatch ${c.toLowerCase() === String(v).toLowerCase() ? 'active' : ''}" style="--c:${c}" data-accent="${c}" title="${c}"></button>`
        ).join('')}<label class="swatch-custom" title="Custom color"><input type="color" data-key="accent" value="${esc(v)}"></label></div>`;
      default:
        return '';
    }
  }

  function renderSettings() {
    const s = state.settings;
    const root = $('#settings-root');
    const scroll = $('#view-settings').scrollTop;
    const nav = [...SCHEMA.map((sec) => [sec.title, sec.icon]), ['Download engine', 'cpu'], ['About', 'info']];
    root.innerHTML =
      `<nav class="set-nav"><label class="search">${icon('search')}<input id="set-search" type="search" placeholder="Find a setting" spellcheck="false" value="${esc(state.setQ || '')}"></label>${nav
        .map(([t, ic]) => `<button data-sec="${esc(t)}">${icon(ic)}<span>${esc(t)}</span></button>`)
        .join('')}</nav><div class="set-body">` +
      SCHEMA.map(
        (sec) => `
      <section class="settings-section ${state.setOpen.has(sec.title) ? 'open' : ''}" data-title="${esc(sec.title)}">
        <h3>${icon(sec.icon)}${sec.title}</h3>
        <div class="settings-card">
          ${sec.rows
            .filter((r) => !r.show || r.show(s))
            .map((r) =>
              r.type === 'template'
                ? `<div class="setting ${r.more ? 'more' : ''}" style="align-items:flex-start">
                    <div class="setting-text"><div class="setting-label">${r.label}</div><div class="setting-desc">${r.desc}</div>
                      <div class="chips">${TEMPLATE_PRESETS.map(([l, t]) => `<button class="chip" data-template="${esc(t)}">${esc(l)}</button>`).join('')}</div>
                    </div>
                    <div class="setting-control"><input class="input wide mono" type="text" data-key="${r.key}" value="${esc(s[r.key])}" spellcheck="false"></div>
                  </div>`
                : `<div class="setting ${r.more ? 'more' : ''}">
                    <div class="setting-text"><div class="setting-label">${r.label}</div>${r.desc ? `<div class="setting-desc">${r.desc}</div>` : ''}</div>
                    <div class="setting-control">${controlHtml(r, s)}</div>
                  </div>`
            )
            .join('')}
          ${sec.rows.some((r) => r.more) ? `<button class="set-more" aria-expanded="${state.setOpen.has(sec.title)}"><span>${state.setOpen.has(sec.title) ? 'Fewer options' : 'More options'}</span>${icon('chevronRight')}</button>` : ''}
        </div>
      </section>`
      ).join('') +
      `<section class="settings-section" id="settings-engine" data-title="Download engine">
        <h3>${icon('cpu')}Download engine</h3>
        <div class="settings-card" id="engine-card"></div>
      </section>
      <section class="settings-section" data-title="About">
        <h3>${icon('info')}About</h3>
        <div class="settings-card">
          <div class="setting">
            <div class="setting-text">
              <div class="setting-label">Stashr ${esc(state.appInfo ? state.appInfo.version : '')}</div>
              <div class="setting-desc">Powered by yt-dlp and FFmpeg. Only download content you own or have permission to save, and respect each site’s terms.</div>
            </div>
            <div class="setting-control">
              <button class="btn btn-sm btn-ghost" id="open-data">${icon('folder')}Data folder</button>
            </div>
          </div>
          <div class="setting">
            <div class="setting-text"><div class="setting-label">Updates</div><div class="setting-desc" id="update-note">${updateNote()}</div></div>
            <div class="setting-control"><button class="btn btn-sm btn-primary" id="update-now" ${state.update ? '' : 'hidden'}>${icon('download')}Update now</button><button class="btn btn-sm btn-outline" id="check-update">${icon('refresh')}Check now</button></div>
          </div>
          <div class="setting">
            <div class="setting-text"><div class="setting-label">Check downloads</div><div class="setting-desc">Tests the engine, video tools, your save folder and a connection to YouTube.</div></div>
            <div class="setting-control"><button class="btn btn-sm btn-outline" id="run-diagnose">${icon('check')}Run check</button></div>
          </div>
          <div class="diagnose" id="diagnose" hidden></div>
          <div class="setting">
            <div class="setting-text"><div class="setting-label">Reset settings</div><div class="setting-desc">Restore every option to its default. Your library is kept.</div></div>
            <div class="setting-control"><button class="btn btn-sm btn-ghost" id="reset-settings">Reset</button></div>
          </div>
          <div class="setting">
            <div class="setting-text"><div class="setting-label">Uninstall Stashr</div><div class="setting-desc">Removes the app from this computer. Your downloaded videos and music are always kept.</div></div>
            <div class="setting-control"><button class="btn btn-sm btn-danger" id="uninstall-app">${icon('trash')}Uninstall</button></div>
          </div>
        </div>
      </section>
      <div class="empty" id="set-none" hidden><p class="empty-title">No setting matches</p></div></div>`;
    renderEngineSection();
    bindSettings(root);
    $('#update-now').addEventListener('click', updateNow);
    $('#set-search').addEventListener('input', (e) => {
      state.setQ = e.target.value;
      filterSettings();
    });
    $('.set-nav', root).addEventListener('click', (e) => {
      const b = e.target.closest('[data-sec]');
      if (!b) return;
      state.setQ = $('#set-search').value = '';
      filterSettings();
      $(`.settings-section[data-title="${CSS.escape(b.dataset.sec)}"]`).scrollIntoView({ block: 'start', behavior: state.settings.reduceMotion ? 'auto' : 'smooth' });
    });
    $$('.set-more', root).forEach((b) =>
      b.addEventListener('click', () => {
        const sec = b.closest('.settings-section');
        const on = sec.classList.toggle('open');
        state.setOpen[on ? 'add' : 'delete'](sec.dataset.title);
        b.setAttribute('aria-expanded', on);
        $('span', b).textContent = on ? 'Fewer options' : 'More options';
      })
    );
    filterSettings();
    $('#view-settings').scrollTop = scroll;
    spySettings();
  }

  function filterSettings() {
    const words = (state.setQ || '').toLowerCase().split(/\s+/).filter(Boolean);
    let any = false;
    $('#settings-root').classList.toggle('searching', words.length > 0);
    $$('#settings-root .settings-section').forEach((sec) => {
      const title = sec.dataset.title.toLowerCase();
      let shown = 0;
      $$('.setting', sec).forEach((r) => {
        const text = `${title} ${r.textContent.toLowerCase()}`;
        r.classList.toggle('filtered', !words.every((w) => text.includes(w)));
        if (!r.classList.contains('filtered')) shown++;
      });
      sec.hidden = !shown;
      any = any || shown > 0;
    });
    $('#set-none').hidden = any;
  }
  function spySettings() {
    const top = $('#view-settings').getBoundingClientRect().top;
    let cur = null;
    const secs = $$('#settings-root .settings-section:not([hidden])');
    for (const sec of secs) if (!cur || sec.getBoundingClientRect().top - top < 140) cur = sec;
    const v = $('#view-settings');
    if (secs.length && v.scrollTop + v.clientHeight >= v.scrollHeight - 4 && v.scrollTop > 0) cur = secs[secs.length - 1];
    $$('.set-nav [data-sec]').forEach((b) => b.classList.toggle('active', !!cur && b.dataset.sec === cur.dataset.title));
  }
  $('#view-settings').addEventListener('scroll', spySettings, { passive: true });
  function openSettingsAt(label) {
    state.setQ = '';
    for (const sec of SCHEMA) if (sec.rows.some((r) => r.more && r.label === label)) state.setOpen.add(sec.title);
    setView('settings');
    const row = $$('#settings-root .setting').find((r) => $('.setting-label', r)?.textContent.trim() === label);
    if (!row) return;
    row.scrollIntoView({ block: 'center' });
    row.classList.add('flash');
    setTimeout(() => row.classList.remove('flash'), 1600);
  }

  function renderEngineSection() {
    const card = $('#engine-card');
    if (!card) return;
    const e = state.engine || {};
    const p = state.engineProgress;
    const busy = p && p.state === 'downloading';
    const pct = busy && p.total ? Math.round((p.received / p.total) * 100) : 0;
    const s = state.settings;
    card.innerHTML = `
      <div class="setting">
        <div class="setting-text engine-card">
          <div class="engine-icon">${icon('cpu')}</div>
          <div>
            <div class="setting-label">yt-dlp ${e.version ? `<span class="muted" style="font-weight:500">${esc(e.version)}</span>` : ''}</div>
            <div class="setting-desc">${
              busy
                ? `Downloading the latest version… ${pct ? `${pct}%` : ''}`
                : e.installed
                ? `Installed${e.custom ? ' (custom path)' : ''}. Sites change often — keep it up to date.`
                : 'Not installed. Stashr needs it to download videos.'
            }</div>
          </div>
        </div>
        <div class="setting-control">
          ${busy ? `<div class="progress inline"><div style="width:${pct}%"></div></div>` : ''}
          ${
            e.custom
              ? ''
              : `<button class="btn btn-sm ${e.installed ? 'btn-outline' : 'btn-primary'}" id="engine-install" ${busy ? 'disabled' : ''}>
                  ${icon('refresh', busy ? 'spin' : '')}${e.installed ? 'Check for updates' : 'Install now'}</button>`
          }
        </div>
      </div>
      <div class="setting">
        <div class="setting-text"><div class="setting-label">Update automatically</div><div class="setting-desc">Checks for a new engine every few days on launch.</div></div>
        <div class="setting-control"><label class="switch"><input type="checkbox" data-key="autoUpdateEngine" ${s.autoUpdateEngine ? 'checked' : ''}><span></span></label></div>
      </div>
      <div class="setting">
        <div class="setting-text"><div class="setting-label">FFmpeg</div><div class="setting-desc">${
          e.ffmpeg ? 'Bundled — used for merging, conversion and embedding.' : 'Not found. Merging and audio conversion won’t work.'
        }</div></div>
        <div class="setting-control"><span class="${e.ffmpeg ? '' : 'missing-tag'}">${e.ffmpeg ? icon('check') : icon('alert')}</span></div>
      </div>
      <div class="setting">
        <div class="setting-text"><div class="setting-label">Custom yt-dlp path</div><div class="setting-desc">Advanced. Leave empty to use the built-in engine.</div></div>
        <div class="setting-control">
          <span class="mono path-chip" title="${esc(s.ytdlpPath || '')}">${s.ytdlpPath ? esc(s.ytdlpPath) : 'Built-in'}</span>
          <button class="btn btn-sm btn-outline" id="ytdlp-choose">Choose…</button>
          ${s.ytdlpPath ? '<button class="btn btn-sm btn-ghost" id="ytdlp-reset">Use built-in</button>' : ''}
        </div>
      </div>`;
    const choose = $('#ytdlp-choose', card);
    if (choose)
      choose.addEventListener('click', async () => {
        const file = await api.chooseFile('Choose the yt-dlp program');
        if (!file) return;
        if (await saveSetting({ ytdlpPath: file })) {
          toast('Custom yt-dlp selected', 'success', 1800);
          refreshEngine();
        }
      });
    const resetPath = $('#ytdlp-reset', card);
    if (resetPath)
      resetPath.addEventListener('click', async () => {
        if (await saveSetting({ ytdlpPath: '' })) refreshEngine();
      });
    const btn = $('#engine-install', card);
    if (btn)
      btn.addEventListener('click', async () => {
        try {
          await api.installEngine();
        } catch (err) {
          toast(cleanErr(err), 'error');
        }
      });
    bindSettings(card);
  }

  function validate(key, value) {
    if (key === 'filenameTemplate') {
      if (!/%\(.+?\)s/.test(value.replace(/%\(ext\)s/g, ''))) return 'The pattern needs at least one field, like %(title)s';
      if (!/\.%\(ext\)s$/.test(value)) return 'The pattern must end with .%(ext)s';
    }
    if (key === 'rateLimit' && value && !/^\d+(\.\d+)?[KMG]?$/i.test(value)) return 'Use a number with K, M or G, like 5M';
    if (key === 'proxy' && value && !/^(https?|socks4a?|socks5h?):\/\//i.test(value)) return 'Proxy must start with http://, https:// or socks5://';
    return '';
  }

  function bindSettings(root) {
    $$('input[type="checkbox"][data-key]', root).forEach((el) =>
      el.addEventListener('change', async () => {
        await saveSetting({ [el.dataset.key]: el.checked });
        if (el.dataset.key === 'subtitles') renderSettings();
        if (el.dataset.key === 'hardwareDecode') toast('Restart Stashr to apply this change', 'info', 5000, { label: 'Restart now', action: () => api.relaunch() });
      })
    );
    $$('.segmented[data-key]', root).forEach((seg) =>
      seg.addEventListener('click', async (e) => {
        const b = e.target.closest('button');
        if (!b) return;
        $$('button', seg).forEach((x) => x.classList.toggle('active', x === b));
        await saveSetting({ [seg.dataset.key]: b.dataset.value });
      })
    );
    $$('select[data-key]', root).forEach((el) => el.addEventListener('change', () => saveSetting({ [el.dataset.key]: el.value })));
    $$('input[type="range"][data-key]', root).forEach((el) => {
      el.addEventListener('input', () => (el.nextElementSibling.textContent = el.value + (el.dataset.unit || '')));
      el.addEventListener('change', () => saveSetting({ [el.dataset.key]: Number(el.value) }));
    });
    $$('input[type="text"][data-key]', root).forEach((el) => {
      const commit = async () => {
        const value = el.value.trim();
        if (value === String(state.settings[el.dataset.key] ?? '')) return;
        const problem = validate(el.dataset.key, value);
        if (problem) {
          toast(problem, 'error');
          el.value = state.settings[el.dataset.key];
          return;
        }
        const saved = await saveSetting({ [el.dataset.key]: value });
        if (!saved) {
          el.value = state.settings[el.dataset.key] ?? '';
          return;
        }
        toast('Saved', 'success', 1400);
      };
      el.addEventListener('change', commit);
      el.addEventListener('keydown', (e) => e.key === 'Enter' && el.blur());
    });
    $$('input[type="color"][data-key]', root).forEach((el) => {
      el.addEventListener('input', () => document.documentElement.style.setProperty('--accent', el.value));
      el.addEventListener('change', async () => {
        await saveSetting({ accent: el.value });
        renderSettings();
      });
    });
    $$('[data-look]', root).forEach((el) =>
      el.addEventListener('click', async () => {
        await saveSetting({ palette: el.dataset.look, accent: el.dataset.lookAccent });
        renderSettings();
      })
    );
    $$('[data-accent]', root).forEach((el) =>
      el.addEventListener('click', async () => {
        await saveSetting({ accent: el.dataset.accent });
        renderSettings();
      })
    );
    $$('[data-template]', root).forEach((el) =>
      el.addEventListener('click', async () => {
        await saveSetting({ filenameTemplate: el.dataset.template });
        renderSettings();
        toast('File name pattern updated', 'success', 1600);
      })
    );
    $$('[data-folder]', root).forEach((el) =>
      el.addEventListener('click', async () => {
        if (el.dataset.folder === 'open') return api.openFolder();
        const dir = await api.chooseFolder(state.settings.downloadDir);
        if (dir) {
          await saveSetting({ downloadDir: dir });
          renderSettings();
        }
      })
    );
    const data = $('#open-data', root);
    if (data) data.addEventListener('click', () => api.openDataFolder());
    const diag = $('#run-diagnose', root);
    if (diag)
      diag.addEventListener('click', async () => {
        const box = $('#diagnose', root);
        diag.disabled = true;
        box.hidden = false;
        box.innerHTML = `<div class="diag-row">${icon('refresh', 'spin')}<span>Checking… this takes a few seconds</span></div>`;
        let checks = [];
        try {
          checks = await api.diagnose();
        } catch (err) {
          checks = [{ label: 'Check', ok: false, detail: cleanErr(err) }];
        }
        diag.disabled = false;
        const allOk = checks.every((c) => c.ok);
        box.innerHTML =
          checks
            .map((c) => `<div class="diag-row ${c.ok ? 'ok' : 'bad'}">${icon(c.ok ? 'check' : 'alert')}<b>${esc(c.label)}</b><span>${esc(c.detail || '')}</span></div>`)
            .join('') +
          `<div class="diag-sum ${allOk ? 'ok' : 'bad'}">${allOk ? 'Everything works. Downloads are ready to go.' : 'Something needs attention — see the red items above.'}</div>`;
      });
    const upd = $('#check-update', root);
    if (upd)
      upd.addEventListener('click', async () => {
        upd.disabled = true;
        try {
          const info = await api.checkAppUpdate();
          if (info && info.available) announceUpdate(info);
          else toast(`You’re on the latest version (${(state.appInfo && state.appInfo.version) || ''})`, 'success', 2600);
        } catch (err) {
          toast(`Couldn’t check for updates: ${cleanErr(err)}`, 'error', 5000);
        } finally {
          upd.disabled = false;
          const note = $('#update-note', root);
          if (note) note.innerHTML = updateNote();
        }
      });
    const uninstall = $('#uninstall-app', root);
    if (uninstall)
      uninstall.addEventListener('click', async () => {
        const res = await confirmDialog({
          title: 'Uninstall Stashr?',
          text: 'Stashr will be removed from this computer. Your downloaded videos and music stay where they are.',
          checkbox: 'Also delete settings, library list and thumbnails',
          ok: 'Uninstall',
          danger: true,
        });
        if (!res) return;
        const out = await api.uninstall({ removeData: res.checked });
        if (out && out.message) toast(out.message, out.ok ? 'info' : 'error', 7000);
      });
    const reset = $('#reset-settings', root);
    if (reset)
      reset.addEventListener('click', async () => {
        const ok = await confirmDialog({ title: 'Reset all settings?', text: 'Every option goes back to its default. Your library is kept.', ok: 'Reset' });
        if (!ok) return;
        state.settings = await api.resetSettings();
        applyAppearance();
        renderSettings();
        toast('Settings restored to defaults', 'success');
      });
  }

  /* ================================================================
     Keyboard shortcuts
     ================================================================ */
  document.addEventListener('keydown', (e) => {
    const mod = e.ctrlKey || e.metaKey;
    const typing = e.target.closest?.('input, textarea, select');
    if (e.key === 'Escape') {
      if (!$('#menu').hidden) closeMenu();
      else if (state.selecting && ($('#player').hidden || isMini())) setSelecting(false);
    }
    if ($('.dialog-backdrop:not([hidden])')) return;
    if (!mod && e.key === '?' && !typing) return showShortcuts();
    if (!mod && e.key === ' ' && isMini() && !typing && !e.target.closest?.('button')) {
      e.preventDefault();
      return togglePlay();
    }
    if (!mod) return;
    const key = e.key.toLowerCase();
    if (key === 'k') {
      e.preventDefault();
      return pal.open ? closePalette() : openPalette();
    }
    if (key === 'n') {
      e.preventDefault();
      return newPlaylist();
    }
    if (key === 'a' && state.selecting && !typing) {
      e.preventDefault();
      return $('#sel-bar [data-sel="all"]').click();
    }
    if (key === 'f' && state.view !== 'settings' && ($('#player').hidden || isMini())) {
      e.preventDefault();
      if (state.view === 'music') return $('#music-search').focus();
      if (state.view !== 'library') setView('library');
      return $('#lib-search').focus();
    }
    if (key === 'f' && state.view === 'settings') {
      e.preventDefault();
      return $('#set-search').focus();
    }
    if (['1', '2', '3', '4', ','].includes(e.key) || key === 'l') leavePlayer();
    if (e.key === '1') setView('download');
    else if (e.key === '2') setView('library');
    else if (e.key === '3') setView('music');
    else if (e.key === '4' || e.key === ',') setView('settings');
    else if (e.key.toLowerCase() === 'l') {
      e.preventDefault();
      setView('download');
      urlInput.focus();
      urlInput.select();
    } else if (e.key.toLowerCase() === 'v' && state.view === 'download' && document.activeElement !== urlInput && !e.target.closest('input, textarea')) {
      e.preventDefault();
      $('#paste-btn').click();
    }
  });

  /* ================================================================
     Boot
     ================================================================ */
  async function init() {
    hydrateIcons();
    const [settings, appInfo, jobs] = await Promise.all([api.getSettings(), api.appInfo(), api.listDownloads()]);
    state.settings = settings;
    state.appInfo = appInfo;
    document.body.classList.add(`platform-${appInfo.platform}`);
    queueOpts.shuffle = store.get('shuffle', '0') === '1';
    queueOpts.repeat = ['all', 'one'].includes(store.get('repeat', 'off')) ? store.get('repeat', 'off') : 'off';
    applyAppearance();
    jobs.sort((a, b) => a.createdAt - b.createdAt).forEach(renderJob);
    updateQueueChrome();
    await Promise.all([refreshEngine(), loadLibrary()]);
    await loadPlaylists();
    const start = settings.startPage === 'last' ? store.get('view', 'download') : settings.startPage;
    if (start && start !== 'download') setView(start);
    else {
      checkClipboard();
      urlInput.focus();
    }
    updateNetwork();

    // Optional deep-links used by the preview/screenshot tooling
    const qp = new URLSearchParams(location.search);
    if (qp.get('view')) setView(qp.get('view'));
    if (api.isMock && qp.has('demo')) {
      urlInput.value = api.demoUrl;
      fetchInfo(api.demoUrl);
    }
  }

  init().catch((err) => {
    console.error(err);
    toast(`Failed to start: ${cleanErr(err)}`, 'error', 10000);
  });
})();
