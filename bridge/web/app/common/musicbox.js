// Proliferate fork: "music together" (docs/MULTIPLAYER.md "Music together"). GPL-3.0-or-later; see NOTICE.md.
//
// The small music box of a room: everybody in it hears the same YouTube video at the same moment. The host's app keeps
// the queue and the position (bridge/src/mtgar/bridge/Music.java); this page plays the video and keeps to that position.
//
//   - Nothing contacts YouTube until this player presses "Listen along" or adds a song.
//   - The video plays in YouTube's own player, on its own origin. None of YouTube's code runs in this page (which can
//     reach the player's decks): the player is steered with postMessage only.
//   - YouTube's rules: the player stays visible and at least 200 x 200 while it plays. So there is no hidden "audio only"
//     mode; closing the box stops the sound for this player.
//
// Used by views/online.js (host and friend), game.js (a host who reloads at the table) and join.html (a plain browser on
// the home network), so it needs nothing from the app's server except in hostMusic().
import { hostLooks } from './looks.js';
import { tr } from './lang.js';   // the music window's own words

const PLAYER = 'https://www.youtube-nocookie.com';
const VOLUME_KEY = 'app.musicVolume', PLACE_KEY = 'app.musicPlace';
const DRIFT = 1.2;            // seconds apart before the video jumps to the room's position
const SETTLE = 6000;          // ms between two jumps: a jump buffers for a moment, and an ad can't be jumped over
const PLAYING = 1, PAUSED = 2;

const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const load = (k, d) => { try { return JSON.parse(localStorage.getItem(k)) ?? d; } catch { return d; } };
const save = (k, v) => { try { localStorage.setItem(k, JSON.stringify(v)); } catch { /* private mode */ } };

/** The video of a YouTube or YouTube Music link (or a bare id); '' when there is none. */
export function videoId(text) {
  const t = String(text || '').trim();
  if (/^[\w-]{11}$/.test(t)) return t;
  let u;
  try { u = new URL(/^https?:\/\//i.test(t) ? t : 'https://' + t); } catch { return ''; }
  const host = u.hostname.toLowerCase().replace(/^(www|m|music)\./, '');
  let id = '';
  if (host === 'youtu.be') id = u.pathname.slice(1).split('/')[0];
  else if (host === 'youtube.com' || host === 'youtube-nocookie.com')
    id = u.searchParams.get('v') || (u.pathname.match(/^\/(?:shorts|embed|live)\/([^/]+)/) || [])[1] || '';
  return /^[\w-]{11}$/.test(id) ? id : '';
}

/** The playlist of a YouTube link; '' when there is none. */
export function playlistId(text) {
  let u;
  try { u = new URL(/^https?:\/\//i.test(String(text || '').trim()) ? String(text).trim() : 'https://' + String(text || '').trim()); } catch { return ''; }
  if (!/^((www|m|music)\.)?(youtube(-nocookie)?\.com|youtu\.be)$/i.test(u.hostname)) return '';
  const id = u.searchParams.get('list') || '';
  return /^[\w-]{10,64}$/.test(id) && !/^(WL|LL)$/.test(id) ? id : '';
}

/** Where the room is in the song, in seconds. `at` = performance.now() when the state arrived. */
export const roomPosition = (state, at, now) => (state.pos + (state.playing ? now - at : 0)) / 1000;

const clock = ms => { const s = Math.max(0, Math.round(ms / 1000)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`; };

// ------------------------------------------------------------------ YouTube's player, over postMessage

// YouTube plays next to nothing on a page whose address is a number: the app's own (127.0.0.1) and a friend's plain browser
// on the home network. The app's player therefore sits in player.html on "localhost", the same server (see there).
const ownPc = () => /^(127\.0\.0\.1|localhost)$/.test(location.hostname);
function playerFrame(what) {
  const frame = document.createElement('iframe');
  frame.title = 'YouTube player';
  frame.allow = 'autoplay; encrypted-media';
  const base = `http://localhost:${location.port}`;
  frame.src = `${base}/app/player.html?${new URLSearchParams({ ...what, app: location.origin })}`;
  return { frame, origin: base };
}

/** The songs of a playlist, in its order: YouTube's own player reads it (nothing plays). Rejects in words for the player. */
function readPlaylist(list) {
  return new Promise((done, fail) => {
    const { frame, origin } = playerFrame({ list });
    frame.className = 'mb-reader';
    frame.setAttribute('aria-hidden', 'true');
    const say = m => { try { frame.contentWindow.postMessage(JSON.stringify({ ...m, id: 'list', channel: 'widget' }), origin); } catch { /* not loaded yet */ } };
    const ask = setInterval(() => say({ event: 'listening' }), 300);
    const end = (f, v) => { clearInterval(ask); clearTimeout(late); window.removeEventListener('message', heard); frame.remove(); f(v); };
    const heard = e => {
      if (e.source !== frame.contentWindow || e.origin !== origin) return;
      let m; try { m = JSON.parse(e.data); } catch { return; }
      const ids = m.info && Array.isArray(m.info.playlist) ? m.info.playlist.filter(x => /^[\w-]{11}$/.test(x)) : [];
      if (ids.length) end(done, [...new Set(ids)]);
    };
    const late = setTimeout(() => end(fail, new Error("YouTube didn't open that playlist. Private playlists can't be read: set it to Unlisted or Public.")), 12000);
    window.addEventListener('message', heard);
    document.body.append(frame);
  });
}

// ---- "Hide": the video in a small window of its own, which the player may minimise (player.html). The app itself never covers or hides it.
const AWAY_KEY = 'app.musicAway';
let away = null, awayN = 0, awayHas = null;   // awayHas: the song the window was opened with
const isAway = () => !!away && !away.closed;
function awayUrl(what) {
  return `http://localhost:${location.port}/app/player.html?${new URLSearchParams({ ...what, win: 1, app: location.origin, lang: document.documentElement.lang || 'en', title: `${tr('Music')} · Proliferate`,
    none: tr('Nothing is playing'), say: tr('You can minimise this window. Closing it puts the video back in the game.') })}`;
}
/** Only right after a click: browsers open no window otherwise. */
function sendAway() {
  if (isAway()) return true;
  const w = 340, h = 290, x = (screen.availLeft || 0) + screen.availWidth - w - 24, y = (screen.availTop || 0) + screen.availHeight - h - 48;
  // opened with the song in it: loading a second page into a window that is just opening can crash the browser
  const now = listening && state?.now; awayHas = now ? { id: now.id, n: String(++awayN) } : null;
  away = window.open(awayUrl(now ? { v: now.id, start: Math.max(0, Math.floor(roomPosition(state, stateAt, performance.now()))), n: awayHas.n } : {}), 'proliferate-music', `popup=yes,width=${w},height=${h},left=${x},top=${y}`);
  if (!away) { musicTrouble('The browser blocked the music window. Allow pop-ups for this page and try again.'); return false; }
  return true;
}
function callBack() { if (isAway()) away.close(); away = null; }
window.addEventListener('pagehide', callBack);

function youtubePlayer(box, id, start, volume, on) {
  let frame, from = PLAYER, n = '';
  if (ownPc() && isAway()) {
    const has = awayHas?.id === id; n = has ? awayHas.n : String(++awayN); awayHas = null; from = `http://localhost:${location.port}`;
    frame = { contentWindow: away, remove() {} };
    if (!has) away.location.replace(awayUrl({ v: id, start: Math.max(0, Math.floor(start)), n }));
  } else if (ownPc()) ({ frame, origin: from } = playerFrame({ v: id, start: Math.max(0, Math.floor(start)) }));
  else {
  frame = document.createElement('iframe');
  frame.title = 'YouTube player';
  frame.allow = 'autoplay; encrypted-media';
  frame.referrerPolicy = 'strict-origin-when-cross-origin';   // YouTube refuses to play without it (error 153)
  const q = new URLSearchParams({ enablejsapi: 1, autoplay: 1, controls: 0, disablekb: 1, playsinline: 1, rel: 0, iv_load_policy: 3,
    start: Math.max(0, Math.floor(start)), origin: location.origin });
  frame.src = `${PLAYER}/embed/${id}?${q}`;
  }
  const p = { time: 0, timeAt: 0, state: -1, length: 0, live: false, ready: false };
  const post = m => { try { frame.contentWindow.postMessage(JSON.stringify({ ...m, id: 'music', channel: 'widget' }), from); } catch { /* not loaded yet */ } };
  p.call = (func, ...args) => post({ event: 'command', func, args });
  // the player answers once it has loaded; until then it is asked again
  const hello = setInterval(() => post({ event: 'listening' }), 300);
  const heard = e => {
    if (e.source !== frame.contentWindow || e.origin !== from) return;
    if (n && (!e.data || e.data.n !== n)) return;
    let m; try { m = JSON.parse(n ? e.data.data : e.data); } catch { return; }
    if (!p.ready) {
      p.ready = true;
      clearInterval(hello);
      p.call('addEventListener', 'onStateChange');
      p.call('addEventListener', 'onError');
      p.call('setVolume', volume());
      on.ready();
    }
    const i = m.info;
    if (m.event === 'onError') { on.error(Number(i && typeof i === 'object' ? i.errorCode : i)); return; }
    if (m.event === 'onStateChange') { setState(Number(i)); return; }
    if (!i || typeof i !== 'object') return;
    if (typeof i.currentTime === 'number') { p.time = i.currentTime; p.timeAt = performance.now(); }
    if (typeof i.duration === 'number') p.length = i.duration;
    if (i.videoData) { p.live = !!i.videoData.isLive; p.video = i.videoData.video_id || p.video; }
    if (typeof i.playerState === 'number') setState(i.playerState);
  };
  function setState(s) { if (s === p.state) return; const before = p.state; p.state = s; on.state(s, before); }
  /** The position now (the player only tells it a few times a second). */
  p.position = () => p.time + (p.state === PLAYING ? (performance.now() - p.timeAt) / 1000 : 0);
  p.remove = () => { clearInterval(hello); window.removeEventListener('message', heard); frame.remove(); };
  window.addEventListener('message', heard);
  if (!n) box.append(frame);
  return p;
}

// ------------------------------------------------------------------ the box

let bar = false;   // 0.7.1: on a PC the music is a bar at the edge of the window, in its own strip; a phone keeps the small box
let el = null, player = null, state = null, stateAt = 0, send = null, sync = 0;
let expanded = false, listening = false, lastJump = 0, shown = 0, held = false, ourPause = false, reported = '', trouble = '';
const $ = s => el.querySelector(s);
const volume = () => Math.max(0, Math.min(100, Number(load(VOLUME_KEY, 50))));

/** The room's music as the host sent it. sendOp(op) sends a request back. */
export function showMusic(next, sendOp) {
  send = sendOp;
  state = next;
  stateAt = performance.now();
  if (!el) build();
  seeTable();
  paint();
  follow();
}

/** The room is gone (or this player left it): everything off. */
export function endMusic() {
  clearInterval(polling); polling = 0; hosting = false;
  if (!el) return;
  stopListening();
  el.remove(); el = null; strip();
  clearInterval(watch); watch = 0;
  el = null; state = null; send = null; expanded = false; trouble = ''; atTable = false;
}

/** The game starts: the mini player (the video and one line); everything else is behind "+". */
let watch = 0;
function seeTable() {
  const table = !!document.querySelector('.tw-table');
  if (!el || table === atTable) return;
  atTable = table;
  el.classList.toggle('mb-folded', table || bar);
  if (state) paint();
  place();
}

export function musicTrouble(text) {
  trouble = text;
  if (el) { paint(); setTimeout(() => { if (trouble === text) { trouble = ''; if (el) paint(); } }, 6000); }
}

function build() {
  el = document.createElement('section');
  el.className = 'mb';
  el.setAttribute('aria-label', 'Music for the room');
  el.innerHTML = `
    <button type="button" class="mb-pill" data-open><span class="mb-note" aria-hidden="true">♫</span> <span data-pilltext>Music</span></button>
    <div class="mb-panel" hidden>
      <div class="mb-head"><span class="mb-note" aria-hidden="true">♫</span><b data-name>Music</b><span class="mb-spacer"></span><span class="mb-skip"></span>
        <button type="button" class="mb-x" data-fold aria-label="Hide the queue"></button>
        <button type="button" class="mb-x" data-close aria-label="Close">×</button></div>
      <div class="mb-player" hidden></div>
      <div class="mb-now"></div>
      <label class="mb-vol" hidden><span>Volume</span><input type="range" min="0" max="100" step="1" aria-label="Music volume, only for you"></label>
      <div class="mb-more">
        <div class="mb-buttons"></div>
        <form class="mb-add"><input type="text" maxlength="300" placeholder="Paste a YouTube song or playlist" aria-label="YouTube song or playlist link" spellcheck="false" autocomplete="off"><button type="submit" class="btn sm">Add</button></form>
        <p class="mb-say" aria-live="polite"></p>
        <div class="mb-list" hidden></div>
        <ol class="mb-queue"></ol>
        <label class="mb-open" hidden><input type="checkbox"> Friends may pause and skip everything</label>
      </div>
    </div>`;
  bar = !document.documentElement.classList.contains('phone') && innerWidth >= 800;
  if (bar) buildBar();
  document.body.append(el);
  // keys typed here are not the table's shortcuts
  for (const t of ['keydown', 'keyup']) el.addEventListener(t, e => e.stopPropagation());
  $('[data-open]').onclick = () => { if (!moved) open(); };
  $('[data-close]').onclick = () => { if (bar) { el.classList.add('mb-folded'); paint(); return; } expanded = false; stopListening(); paint(); place(); };
  $('[data-fold]').onclick = () => { el.classList.toggle('mb-folded'); paint(); place(); };
  const vol = $('.mb-vol input');
  vol.value = volume();
  vol.oninput = () => { save(VOLUME_KEY, Number(vol.value)); if (player) player.call('setVolume', volume()); };
  $('.mb-open input').onchange = e => send({ op: 'open', on: e.target.checked });
  $('.mb-add').onsubmit = e => { e.preventDefault(); add(); };
  el.addEventListener('click', e => {
    const b = e.target.closest('[data-op]');
    if (b && b.dataset.op === 'shuffle') send({ op: 'shuffle', on: !state.shuffle });
    else if (b) send({ op: b.dataset.op, n: Number(b.dataset.n) || 0 });
    else if (e.target.closest('[data-listen]')) startListening();
    else if (e.target.closest('[data-resume]')) { held = false; lastJump = 0; follow(); paint(); }
  });
  drag();
  place();
  watch = setInterval(() => { seeTable(); tick(); }, 1000);   // the table opens without a word from the room
}

async function add() {
  const input = $('.mb-add input'), button = $('.mb-add button');
  const id = videoId(input.value), list = playlistId(input.value);
  if (!id && list) { addPlaylist(list); return; }
  if (!id) { musicTrouble(/[?&]list=(WL|LL)\b/.test(input.value) ? "That list is private to you, so YouTube doesn't share it. Make a playlist that is Unlisted or Public." : 'That is not a YouTube link.'); return; }
  button.disabled = true;
  let title = '';
  try {
    const r = await fetch('https://www.youtube.com/oembed?format=json&url=' + encodeURIComponent('https://www.youtube.com/watch?v=' + id), { referrerPolicy: 'no-referrer', credentials: 'omit', signal: AbortSignal.timeout(6000) });
    if (r.ok) title = String((await r.json()).title || '');
    else if ([400, 401, 403, 404].includes(r.status)) { musicTrouble("YouTube doesn't let other apps play that video. Try another upload of the song."); if (el) button.disabled = false; return; }
  } catch { /* no title: the video may still play */ }
  if (!el || !send) return;
  button.disabled = false;
  input.value = '';
  send({ op: 'add', id, title });
  if (list) offerPlaylist(list);
}

/** A song's link out of a playlist: the song is added, the rest is one press away. */
function offerPlaylist(list) {
  const box = $('.mb-list');
  box.hidden = false;
  box.innerHTML = '<button type="button" class="btn sm" data-all>Add its whole playlist too</button><button type="button" class="mb-x" data-no aria-label="No, only the song">×</button>';
  box.querySelector('[data-all]').onclick = () => addPlaylist(list);
  box.querySelector('[data-no]').onclick = () => { box.hidden = true; };
}

const LIST_MAX = 100;   // Music.MAX_AT_ONCE
async function addPlaylist(list) {
  if (!ownPc()) { musicTrouble('A playlist can only be added in the Proliferate app.'); return; }
  const box = $('.mb-list'), button = $('.mb-add button');
  box.hidden = false; box.innerHTML = '<span class="spinner"></span> <span>Reading the playlist…</span>';
  button.disabled = true;
  try {
    const all = await readPlaylist(list);
    if (!el || !send) return;
    const have = new Set([state.now, ...state.queue].filter(Boolean).map(s => s.id));
    const songs = all.filter(id => !have.has(id)).slice(0, LIST_MAX).map(id => ({ id, title: '' }));
    if (!songs.length) { musicTrouble('All of its songs are in the queue already.'); return; }
    // the names: a few at a time; a song without one still plays, one YouTube refuses to other apps is left out
    let next = 0, done = 0;
    const names = async () => {
      while (next < songs.length) {
        const s = songs[next++];
        try {
          const r = await fetch('https://www.youtube.com/oembed?format=json&url=' + encodeURIComponent('https://www.youtube.com/watch?v=' + s.id), { referrerPolicy: 'no-referrer', credentials: 'omit', signal: AbortSignal.timeout(6000) });
          if (r.ok) s.title = String((await r.json()).title || '').slice(0, 100);
          else if ([400, 401, 403, 404].includes(r.status)) s.off = true;
        } catch { /* no name */ }
        done++;
        if (el) { const t = box.querySelector('span:last-child'); if (t) t.textContent = `Reading the playlist… ${done} of ${songs.length}`; }
      }
    };
    await Promise.all(Array.from({ length: 8 }, names));
    if (!el || !send) return;
    const good = songs.filter(s => !s.off).map(({ id, title }) => ({ id, title }));
    if (!good.length) { musicTrouble("YouTube doesn't let other apps play the songs of that playlist."); return; }
    send({ op: 'addAll', songs: good });
    $('.mb-add input').value = '';
    const left = all.length - good.length;
    musicTrouble(`Added ${good.length} song${good.length === 1 ? '' : 's'}${left > 0 ? ` of ${all.length}` : ''}.`);
  } catch (e) { musicTrouble(e.message); } finally {
    if (el) { box.hidden = true; box.innerHTML = ''; button.disabled = false; }
  }
}

// ------------------------------------------------------------------ the bar (PC)

const SIDE_KEY = 'app.musicSide';
const side = () => load(SIDE_KEY, 'bottom') === 'top' ? 'top' : 'bottom';
function shut() { expanded = false; el.classList.add('mb-folded'); paint(); place(); }
const folded = () => el.classList.contains('mb-folded');
function open() { expanded = true; el.classList.toggle('mb-folded', bar && !!state?.now); paint(); place(); }

function buildBar() {
  el.classList.add('mb-asbar', 'mb-folded');
  el.insertAdjacentHTML('beforeend', `<div class="mb-bar" hidden><span class="mb-note" aria-hidden="true">♫</span><div class="mb-bt"><b></b><span class="mb-dim"></span></div><span class="mb-time mb-dim"></span><span class="mb-bb"></span>
    <label class="mb-bv" title="Volume, only for you" hidden><input type="range" min="0" max="100" step="1" aria-label="Music volume, only for you"></label>
    <button type="button" class="btn sm" data-queue aria-expanded="false">Queue</button><button type="button" class="btn sm" data-hide hidden></button><button type="button" class="mb-x" data-side></button><button type="button" class="mb-x" data-off title="Stop listening and close the bar" aria-label="Stop listening and close the bar">×</button><i class="mb-line"></i></div>`);
  el.append($('.mb-player'));   // stands at the table's side or over the bar, never on the cards
  $('[data-queue]').onclick = () => { el.classList.toggle('mb-folded'); paint(); };
  $('[data-hide]').onclick = () => {
    const back = isAway();
    if (back) callBack(); else if (!sendAway()) return;
    save(AWAY_KEY, !back); fresh();
    if (!back) { expanded = false; el.classList.add('mb-folded'); }   // the Music button brings the bar back; the song plays on
    paint(); place();
  };
  $('[data-side]').onclick = () => { save(SIDE_KEY, side() === 'top' ? 'bottom' : 'top'); paint(); place(); };
  $('[data-off]').onclick = () => { expanded = false; el.classList.add('mb-folded'); stopListening(); paint(); place(); };
  const v = $('.mb-bv input'); v.value = volume(); v.oninput = () => { save(VOLUME_KEY, Number(v.value)); $('.mb-vol input').value = v.value; if (player) player.call('setVolume', volume()); };
  el.addEventListener('click', e => {   // the first time, what YouTube sees is read before anything is loaded from it
    if (!e.target.closest('[data-start]')) return;
    if (load('app.musicSeen', false)) startListening(); else { el.classList.remove('mb-folded'); paint(); }
  });
  window.addEventListener('resize', strip);
}

function paintBar() {
  const s = state, now = s.now, up = side() === 'top', queue = !folded();
  $('.mb-pill').hidden = expanded || atTable;
  $('.mb-bar').hidden = !expanded;
  $('.mb-bt b').textContent = now ? now.title || 'YouTube video' : 'Nothing is playing';
  $('.mb-bt span').textContent = now ? `added by ${now.by}${s.playing ? '' : ' · paused'}` : 'Add a song: everyone in the room can listen along';
  html('.mb-bb', !now ? '' : [
    !listening ? '<button type="button" class="btn sm primary" data-start>Listen along</button>' : held ? '<button type="button" class="btn sm primary" data-resume>Back in time</button>' : '',
    s.control ? `<button type="button" class="mb-x" data-op="${s.playing ? 'pause' : 'play'}" title="${s.playing ? 'Pause' : 'Play'} for everyone" aria-label="${s.playing ? 'Pause' : 'Play'} for everyone">${s.playing ? '❚❚' : '▶'}</button>` : '',
    s.control || now.mine ? `<button type="button" class="mb-x" data-op="skip" data-n="${now.n}" title="Skip" aria-label="Skip this song">»</button>` : '',
    s.control && (s.queue.length > 1 || s.shuffle) ? `<button type="button" class="mb-x mb-shuffle" data-op="shuffle" aria-pressed="${!!s.shuffle}" title="${s.shuffle ? 'Shuffle is on' : 'Shuffle the waiting songs'}" aria-label="Shuffle">⇄</button>` : ''].join(''));
  $('.mb-bv').hidden = !listening;
  const h = $('[data-hide]'), out = isAway(); h.hidden = !listening || !ownPc(); h.textContent = out ? 'Show the video' : 'Hide the video'; h.title = out ? 'Put the video back in the game' : 'The music plays on. The video moves to a small window that you can minimise';
  $('[data-queue]').textContent = s.queue.length ? `Queue (${s.queue.length})` : 'Add songs'; $('[data-queue]').setAttribute('aria-expanded', String(queue));
  const b = $('[data-side]'); b.textContent = up ? '↓' : '↑'; b.title = up ? 'Move the bar to the bottom' : 'Move the bar to the top'; b.setAttribute('aria-label', b.title);
  $('[data-fold]').hidden = true; $('[data-close]').setAttribute('aria-label', 'Close the queue');
  const t = document.querySelector('.tw-b-music');
  if (t) { t.hidden = false; t.classList.toggle('tw-on', expanded); t.setAttribute('aria-expanded', String(expanded)); t.title = now ? `Music: ${now.title || 'YouTube video'}` : 'Music for the room'; t.onclick = () => !expanded ? open() : isAway() ? shut() : $('[data-off]').click(); }
  tick(); strip();
}

function tick() {
  if (!bar || !el || !state) return;
  const now = state.now, at = now ? Math.max(0, roomPosition(state, stateAt, performance.now())) : 0, all = now?.length ? now.length / 1000 : 0;
  $('.mb-time').textContent = now ? clock(at * 1000) + (all ? ` / ${clock(all * 1000)}` : '') : '';
  $('.mb-line').style.width = all ? Math.min(100, at / all * 100) + '%' : '0';
}

/** The strip the bar has to itself, and the place of the video: the table keeps a corner free for it beside your board. */
let striped = '';
function strip() {
  const shown = !!(bar && el && expanded), root = document.documentElement, video = shown && !!player && !isAway(), was = striped;
  striped = shown ? side() + video : '';
  root.classList.toggle('mb-bottom', shown && side() === 'bottom'); root.classList.toggle('mb-top', shown && side() === 'top');
  const table = document.querySelector('.tw-table'); table?.classList.toggle('tw-hasvid', video);
  if (was !== striped) window.dispatchEvent(new Event('resize'));
  if (!video) return;
  const v = $('.mb-player'), mid = table?.querySelector('.tw-mid')?.getBoundingClientRect();
  if (mid?.width) { v.style.left = mid.left + 'px'; v.style.right = 'auto'; v.style.top = Math.max(4, mid.height >= 200 ? mid.top + (mid.height - 200) / 2 : mid.bottom - 200) + 'px'; v.style.bottom = 'auto'; }
  else { v.style.left = 'auto'; v.style.right = '14px'; v.style.top = 'auto'; v.style.bottom = side() === 'bottom' ? '56px' : '14px'; }
}

function paint() {
  const s = state, now = s.now;
  $('.mb-pill').hidden = expanded;
  $('.mb-panel').hidden = !expanded || bar && folded();
  $('[data-pilltext]').textContent = now ? now.title || 'Music is playing' : 'Music';
  el.classList.toggle('mb-on', !!now && s.playing);
  const isFolded = el.classList.contains('mb-folded');
  $('[data-fold]').textContent = isFolded ? '+' : '–';
  $('[data-fold]').setAttribute('aria-label', isFolded ? 'Show the queue' : 'Hide the queue');
  // the mini player: the video as small as YouTube allows (200 x 200, in sight) and one line with the song, Skip, + and ×
  const mini = isFolded && listening && !!now && !bar;
  el.classList.toggle('mb-mini', mini);
  el.classList.toggle('mb-held', held);
  $('[data-name]').textContent = mini ? now.title || 'YouTube video' : 'Music';
  $('[data-name]').title = mini ? `${now.title || 'YouTube video'} · added by ${now.by}${s.playing ? '' : ' · paused'}` : '';
  html('.mb-skip', mini && (s.control || now.mine) ? `<button type="button" class="mb-x" data-op="skip" data-n="${now.n}" aria-label="Skip this song" title="Skip">»</button>` : '');
  $('.mb-player').hidden = !player || isAway();
  $('.mb-vol').hidden = !listening || bar;
  if (bar) paintBar();
  html('.mb-now', !now ? `<p class="mb-dim">${listening ? 'Nothing is playing. Add a song below.' : 'Add a song and everyone in the room can listen along.'}</p>`
    : `<div class="mb-title">${esc(now.title || 'YouTube video')}</div><div class="mb-dim">Added by ${esc(now.by)}${s.playing ? '' : ' · paused'}</div>`
      + (listening ? (held ? '<button type="button" class="btn sm primary" data-resume>Back in time with the others</button>' : '')
        : `<button type="button" class="btn sm primary" data-listen>Listen along</button>
           <p class="mb-dim mb-small">Plays in YouTube's player, which may show ads. YouTube sees your internet address. Its <a href="https://www.youtube.com/t/terms" target="_blank" rel="noopener">terms</a> and Google's <a href="https://policies.google.com/privacy" target="_blank" rel="noopener">privacy policy</a> apply.</p>`));
  html('.mb-buttons', !now ? '' : [
    s.control && (s.queue.length > 1 || s.shuffle) ? `<button type="button" class="btn sm mb-shuffle" data-op="shuffle" aria-pressed="${!!s.shuffle}" title="${s.shuffle ? 'The waiting songs are mixed. Press for the order they were added in' : 'Mix the waiting songs, for everyone'}">Shuffle${s.shuffle ? ': on' : ''}</button>` : '',
    s.control ? `<button type="button" class="btn sm" data-op="${s.playing ? 'pause' : 'play'}">${s.playing ? 'Pause for everyone' : 'Play for everyone'}</button>` : '',
    s.control || now.mine ? `<button type="button" class="btn sm" data-op="skip" data-n="${now.n}">Skip</button>` : '',
    s.queue.length > 2 && (s.control || s.queue.some(q => q.mine)) ? `<button type="button" class="btn sm" data-op="clear">${s.control ? 'Clear the queue' : 'Remove my songs'}</button>` : ''].join(''));
  html('.mb-queue', s.queue.map(q => `<li><span title="${esc(q.title)}">${esc(q.title || 'YouTube video')}</span><span class="mb-dim">${esc(q.by)}</span>${
    s.control || q.mine ? `<button type="button" class="mb-x" data-op="remove" data-n="${q.n}" aria-label="Remove ${esc(q.title || 'this song')}">×</button>` : ''}</li>`).join(''));
  $('.mb-say').textContent = trouble || s.note || '';
  $('.mb-open').hidden = !s.host;
  $('.mb-open input').checked = s.open;
}
/** Only touches the page when something changed: a button must not be replaced under the pointer every two seconds. */
function html(sel, text) { const n = $(sel); if (n.dataset.html !== text) { n.dataset.html = text; n.innerHTML = text; } }

// ------------------------------------------------------------------ playing in time

function startListening() {
  listening = true; held = false; save('app.musicSeen', true); if (bar && ownPc() && load(AWAY_KEY, false)) sendAway(); if (bar) { expanded = true; el.classList.add('mb-folded'); }
  clearInterval(sync);
  sync = setInterval(follow, 1000);
  follow();
  paint();
  place();
}

function stopListening() {
  listening = false; held = false; ourPause = false; shown = 0;
  clearInterval(sync); sync = 0;
  if (player) { player.remove(); player = null; }
  callBack();
  if (bar) strip();
}

/** The song goes on in its new place. */
function fresh() { if (player) { player.remove(); player = null; } shown = 0; if (listening) follow(); }

function follow() {
  if (!el || !listening) return;
  if (away && away.closed) { away = null; save(AWAY_KEY, false); if (player) { player.remove(); player = null; } shown = 0; open(); }   // closed by hand: the video is back in the game
  const now = state.now;
  if (!now) {
    if (player && isAway()) away.location.replace(awayUrl({}));
    if (player) { player.remove(); player = null; shown = 0; paint(); }
    return;
  }
  const want = roomPosition(state, stateAt, performance.now());
  if (shown !== now.n) {   // another song
    shown = now.n; held = false; ourPause = !state.playing; lastJump = performance.now();
    if (player) player.remove();
    player = youtubePlayer($('.mb-player'), now.id, want, volume, {
      ready: () => { if (!state.playing) player.call('pauseVideo'); },
      state: heardState,
      error: code => {
        if (![2, 5, 100, 101, 150].includes(code)) { musicTrouble(`YouTube can't play this here (error ${code}).`); return; }
        if (!ownPc()) { musicTrouble('YouTube only plays this in the Proliferate app, not in a plain browser. The others can hear it.'); return; }   // says nothing about the song
        musicTrouble("YouTube doesn't let this video play here.");
        send({ op: 'failed', n: now.n });   // skipped for everyone when it is the host's or your own song
      },
    });
    paint(); place();
    return;
  }
  if (!player || !player.ready) return;
  if (!state.playing) {
    if (player.state === PLAYING) { ourPause = true; player.call('pauseVideo'); }
    return;
  }
  if (held) return;
  if (player.state === PAUSED) { ourPause = false; player.call('playVideo'); return; }
  if (player.state !== PLAYING) return;   // loading, or at the end: the host sends the next song
  const key = now.n + ':' + (now.length || 0);
  if (!player.live && player.length > 0 && !now.length && reported !== key && (!player.video || player.video === now.id)) { reported = key; send({ op: 'length', n: now.n, seconds: player.length }); }
  if (player.live || performance.now() - lastJump < SETTLE) return;
  if (Math.abs(player.position() - want) > DRIFT && (!player.length || want < player.length - 1)) {
    lastJump = performance.now();
    player.call('seekTo', want, true);
  }
}

function heardState(now, before) {
  // paused while the room plays, and not by us: this player clicked the video. Their choice, until they press the button
  if (now === PAUSED && before === PLAYING && state && state.playing && !ourPause) { held = true; paint(); }
  if (now === PLAYING) { ourPause = false; if (held) { held = false; lastJump = 0; paint(); } }
}

// a click on the video moves the keyboard into it; the table's shortcuts need it back
window.addEventListener('blur', () => setTimeout(() => {
  const a = document.activeElement;
  if (el && a && a.tagName === 'IFRAME' && el.contains(a)) { a.blur(); window.focus(); }
}, 0));

// ------------------------------------------------------------------ where the box is

let moved = false, atTable = false;
function place(at) {
  if (!el) return;
  if (bar) { strip(); return; }
  const w = Math.max(0, innerWidth - el.offsetWidth - 16), h = Math.max(0, innerHeight - el.offsetHeight - 16);
  // on the left: at the table the settings, the log and the stack are on the right; in the menus it is below the menu
  // a phone: off the hand and the life totals; sideways left of the table's two buttons in the top corner (108 px)
  const p = at || load(PLACE_KEY, null) || (!document.documentElement.classList.contains('phone') ? { x: 0, y: atTable ? 0.45 : 0.72 }
    : !atTable ? { x: 1, y: 0.8 } : innerWidth > innerHeight ? { x: w ? (w - 108) / w : 0, y: 0 } : { x: 1, y: 0.3 });   // parts of the free room, so it stays on a smaller window
  el.style.left = 8 + w * Math.min(1, Math.max(0, p.x)) + 'px';
  el.style.top = 8 + h * Math.min(1, Math.max(0, p.y)) + 'px';
}
window.addEventListener('resize', () => place());

function drag() {
  let from = null;
  el.addEventListener('pointerdown', e => {
    moved = false;
    if (e.button || !e.target.closest('.mb-head, .mb-pill') || e.target.closest('.mb-x')) return;
    from = { x: e.clientX - el.offsetLeft, y: e.clientY - el.offsetTop, sx: e.clientX, sy: e.clientY };
  });
  const move = e => {
    if (!from || !el) return;
    if (!moved && Math.hypot(e.clientX - from.sx, e.clientY - from.sy) < 5) return;
    if (!moved) { moved = true; try { el.setPointerCapture(e.pointerId); } catch { /* gone */ } }
    const w = innerWidth - el.offsetWidth - 16, h = innerHeight - el.offsetHeight - 16;
    from.at = { x: w > 0 ? (e.clientX - from.x - 8) / w : 0, y: h > 0 ? (e.clientY - from.y - 8) / h : 0 };
    place(from.at);
  };
  const up = () => { if (from && from.at) save(PLACE_KEY, { x: Math.min(1, Math.max(0, from.at.x)), y: Math.min(1, Math.max(0, from.at.y)) }); from = null; setTimeout(() => { moved = false; }, 0); };
  el.addEventListener('pointermove', move);
  el.addEventListener('pointerup', up);
  el.addEventListener('pointercancel', up);
}

// ------------------------------------------------------------------ the host's own page

let polling = 0, hosting = false;
/** While this app hosts a room: ask it for the music. Safe to call again, and when not hosting. */
export async function hostMusic() {
  if (polling) return;
  const { get, post } = await import('./api.js');
  if (polling) return;
  const take = r => {
    if (r) hostLooks(r, get, post);   // the same question every 2 seconds serves the sleeves and playmats
    if (r && r.hosting) { hosting = true; showMusic(r.music, op); return; }
    clearInterval(polling); polling = 0;
    if (hosting) endMusic();   // not a friend's box: this app isn't hosting, but it may be in somebody else's room
  };
  const op = o => post('/api/online/music', o).then(r => { if (r && r.ok === false) musicTrouble(r.error || 'That did not work.'); if (r && r.music) take(r); }).catch(e => musicTrouble(e.message));
  let busy = false;
  const ask = async () => {
    if (busy) return;
    busy = true;
    try { take(await get('/api/online/music')); } catch { /* the next try */ } finally { busy = false; }
  };
  polling = setInterval(ask, 2000);
  await ask();
}
