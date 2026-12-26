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
import { holdMusic } from './audio.js';
import { hostLooks } from './looks.js';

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

/** Where the room is in the song, in seconds. `at` = performance.now() when the state arrived. */
export const roomPosition = (state, at, now) => (state.pos + (state.playing ? now - at : 0)) / 1000;

const clock = ms => { const s = Math.max(0, Math.round(ms / 1000)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`; };

// ------------------------------------------------------------------ YouTube's player, over postMessage

function youtubePlayer(box, id, start, volume, on) {
  const frame = document.createElement('iframe');
  frame.title = 'YouTube player';
  frame.allow = 'autoplay; encrypted-media';
  frame.referrerPolicy = 'strict-origin-when-cross-origin';   // YouTube refuses to play without it (error 153)
  const q = new URLSearchParams({ enablejsapi: 1, autoplay: 1, controls: 0, disablekb: 1, playsinline: 1, rel: 0, iv_load_policy: 3,
    start: Math.max(0, Math.floor(start)), origin: location.origin });
  frame.src = `${PLAYER}/embed/${id}?${q}`;
  const p = { time: 0, timeAt: 0, state: -1, length: 0, live: false, ready: false };
  const post = m => { try { frame.contentWindow.postMessage(JSON.stringify({ ...m, id: 'music', channel: 'widget' }), PLAYER); } catch { /* not loaded yet */ } };
  p.call = (func, ...args) => post({ event: 'command', func, args });
  // the player answers once it has loaded; until then it is asked again
  const hello = setInterval(() => post({ event: 'listening' }), 300);
  const heard = e => {
    if (e.source !== frame.contentWindow || e.origin !== PLAYER) return;
    let m; try { m = JSON.parse(e.data); } catch { return; }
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
  box.append(frame);
  return p;
}

// ------------------------------------------------------------------ the box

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
  const table = !!document.querySelector('.tw-table');
  if (table !== atTable) {   // the game starts: only the video and its name; the queue is behind "+"
    atTable = table;
    el.classList.toggle('mb-folded', table);
    place();
  }
  paint();
  follow();
}

/** The room is gone (or this player left it): everything off. */
export function endMusic() {
  clearInterval(polling); polling = 0; hosting = false;
  if (!el) return;
  stopListening();
  el.remove();
  el = null; state = null; send = null; expanded = false; trouble = ''; atTable = false;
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
      <div class="mb-head"><span class="mb-note" aria-hidden="true">♫</span><b>Music</b><span class="mb-spacer"></span>
        <button type="button" class="mb-x" data-fold aria-label="Hide the queue"></button>
        <button type="button" class="mb-x" data-close aria-label="Close">×</button></div>
      <div class="mb-player" hidden></div>
      <div class="mb-now"></div>
      <label class="mb-vol" hidden><span>Volume</span><input type="range" min="0" max="100" step="1" aria-label="Music volume, only for you"></label>
      <div class="mb-more">
        <div class="mb-buttons"></div>
        <form class="mb-add"><input type="text" maxlength="300" placeholder="Paste a YouTube link" aria-label="YouTube link" spellcheck="false" autocomplete="off"><button type="submit" class="btn sm">Add</button></form>
        <p class="mb-say" aria-live="polite"></p>
        <ol class="mb-queue"></ol>
        <label class="mb-open" hidden><input type="checkbox"> Friends may pause and skip everything</label>
      </div>
    </div>`;
  document.body.append(el);
  // keys typed here are not the table's shortcuts
  for (const t of ['keydown', 'keyup']) el.addEventListener(t, e => e.stopPropagation());
  $('[data-open]').onclick = () => { if (!moved) { expanded = true; el.classList.remove('mb-folded'); paint(); place(); } };
  $('[data-close]').onclick = () => { expanded = false; stopListening(); paint(); place(); };
  $('[data-fold]').onclick = () => { el.classList.toggle('mb-folded'); paint(); place(); };
  const vol = $('.mb-vol input');
  vol.value = volume();
  vol.oninput = () => { save(VOLUME_KEY, Number(vol.value)); if (player) player.call('setVolume', volume()); };
  $('.mb-open input').onchange = e => send({ op: 'open', on: e.target.checked });
  $('.mb-add').onsubmit = e => { e.preventDefault(); add(); };
  el.addEventListener('click', e => {
    const b = e.target.closest('[data-op]');
    if (b) send({ op: b.dataset.op, n: Number(b.dataset.n) || 0 });
    else if (e.target.closest('[data-listen]')) startListening();
    else if (e.target.closest('[data-resume]')) { held = false; lastJump = 0; follow(); paint(); }
  });
  drag();
  place();
}

async function add() {
  const input = $('.mb-add input'), button = $('.mb-add button');
  const id = videoId(input.value);
  if (!id) { musicTrouble(/[?&]list=/.test(input.value) ? 'That is a whole playlist. Open a song in it and paste that link.' : 'That is not a YouTube link.'); return; }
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
}

function paint() {
  const s = state, now = s.now;
  $('.mb-pill').hidden = expanded;
  $('.mb-panel').hidden = !expanded;
  $('[data-pilltext]').textContent = now ? now.title || 'Music is playing' : 'Music';
  el.classList.toggle('mb-on', !!now && s.playing);
  const folded = el.classList.contains('mb-folded');
  $('[data-fold]').textContent = folded ? '+' : '–';
  $('[data-fold]').setAttribute('aria-label', folded ? 'Show the queue' : 'Hide the queue');
  $('.mb-player').hidden = !player;
  $('.mb-vol').hidden = !listening;
  html('.mb-now', !now ? `<p class="mb-dim">${listening ? 'Nothing is playing. Add a song below.' : 'Add a song and everyone in the room can listen along.'}</p>`
    : `<div class="mb-title">${esc(now.title || 'YouTube video')}</div><div class="mb-dim">Added by ${esc(now.by)}${s.playing ? '' : ' · paused'}</div>`
      + (listening ? (held ? '<button type="button" class="btn sm primary" data-resume>Back in time with the others</button>' : '')
        : `<button type="button" class="btn sm primary" data-listen>Listen along</button>
           <p class="mb-dim mb-small">Plays in YouTube's player, which may show ads. YouTube sees your internet address.</p>`));
  html('.mb-buttons', !now ? '' : [
    s.control ? `<button type="button" class="btn sm" data-op="${s.playing ? 'pause' : 'play'}">${s.playing ? 'Pause for everyone' : 'Play for everyone'}</button>` : '',
    s.control || now.mine ? `<button type="button" class="btn sm" data-op="skip" data-n="${now.n}">Skip</button>` : ''].join(''));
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
  listening = true; held = false;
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
  holdMusic(false);
}

function follow() {
  if (!el || !listening) return;
  const now = state.now;
  if (!now) {
    if (player) { player.remove(); player = null; shown = 0; paint(); }
    holdMusic(false);
    return;
  }
  holdMusic(true);   // as long as the player is here, paused too: the app's own music would start in every pause
  const want = roomPosition(state, stateAt, performance.now());
  if (shown !== now.n) {   // another song
    shown = now.n; held = false; ourPause = !state.playing; lastJump = performance.now();
    if (player) player.remove();
    player = youtubePlayer($('.mb-player'), now.id, want, volume, {
      ready: () => { if (!state.playing) player.call('pauseVideo'); },
      state: heardState,
      error: code => {
        if (![2, 5, 100, 101, 150].includes(code)) { musicTrouble(`YouTube can't play this here (error ${code}).`); return; }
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
  // on the left: at the table the settings, the log and the stack are on the right; in the menus it is below the menu
  const p = at || load(PLACE_KEY, null) || (atTable ? { x: 0, y: 0.45 } : { x: 0, y: 0.72 });   // parts of the free room, so it stays on a smaller window
  const w = Math.max(0, innerWidth - el.offsetWidth - 16), h = Math.max(0, innerHeight - el.offsetHeight - 16);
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
