// Proliferate: "Play with friends" (docs/MULTIPLAYER.md). Host a room (Forge runs the game on your PC; friends join with
// a code and bring their own deck; empty seats get an AI) or join a friend's room. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { tileBracket, ensureExtras } from '../common/decktile.js';   // fork: each deck's estimated bracket
import { autoShorten } from '../common/compact.js';   // fork
import { openLooks } from '../common/looksui.js';
import { onLooks } from '../common/looks.js';   // fork
import { faceHtml } from '../common/faces.js';   // fork
import { picNamed, picHtml } from '../common/rivalpics.js';   // fork
import { api, get, post } from '../common/api.js';
import { h, esc, icon, toast, confirmDialog, deckTitle, isDeckFile } from '../common/ui.js';
import { mountGame, gameMounted, gameDone, gameState, lastWs } from '../common/game.js';
import { QUICK_CHAT, chatLine, guestTarget, cleanRelay, connectLobby, rememberSeat, seatLine, bracketBadge, savedNames, watchersLine } from '../common/lobby.js';
import { guestCodes, hostCodes } from '../common/p2p.js';   // fork: connect with codes
import { showMusic, endMusic, musicTrouble, hostMusic } from '../common/musicbox.js';   // fork: music together
import { friendsPage, hostFriends } from './friends.js';   // fork: friends list and open tables
import { guest, inRoom, paintRoomBar } from '../common/room.js';   // fork: the room stays while you look at your decks
import { qrSvg } from '../common/qr.js';            // R21 connect: the invite as a QR code (made here, no outside service)
import { androidApp } from '../common/platform.js';   // R21 connect: "this phone" wording when the phone app hosts
import { onlineEnabled, comingSoonHtml } from '../common/features.js';   // 2026-12-17: the public build shows "Coming soon"
const DEV = androidApp ? 'phone' : document.documentElement.classList.contains('mac') ? 'Mac' : 'PC';   // 2026-12-20 Mac app: "Mac"   // R23 shell: the app on a phone says "phone" where the PC build says "PC"
// R29 screens (m05): the phone app is also known from the server (/api/status platform, html.android), not only the UA
const onAndroid = () => androidApp || document.documentElement.classList.contains('android');
const onPhone = () => document.documentElement.classList.contains('phone');
let restoreFetch = null;   // guardStatus: one for the app, the screen may be drawn anew meanwhile

const KEY = 'app.online';      // {name, relay, tab, join, format, deck, seats, lan, online, internet, strict, strongAi}  (R16 upnp: internet)
const SESSION = 'online.guest'; // {url, code, key, name}: a reload goes back to the same room and seat

function loadOpts() { try { return JSON.parse(localStorage.getItem(KEY) || '{}') || {}; } catch { return {}; } }
function saveOpts(o) { try { localStorage.setItem(KEY, JSON.stringify(o)); } catch { /* private mode */ } }

export async function render(view, params = {}) {
  // 2026-12-17: the public build (release.properties online=off) has no online play: no Host / Join, no requests to
  // /api/online (the server answers them with 404 "disabled" anyway); an invite deep link (#/online?join=...) lands here too
  if (!(await onlineEnabled())) {
    if (!view.isConnected) return () => {};
    view.innerHTML = comingSoonHtml();
    try { sessionStorage.removeItem(SESSION); } catch { /* private mode */ }
    return () => {};
  }
  const opts = loadOpts();
  let alive = true, poll = 0, lobby = guest.lobby;
  let info = { relayDefault: '', relayConfigured: false, lanPort: 7780, addresses: [], ready: false, hosting: false, graceSeconds: 180,
    appVersion: '', idleWarnSeconds: 120, tailscale: [] };   // R15 live-friends: version (M3), idle limit (M4), Tailscale (S8)
  let deckList = { mine: [], precons: [] };
  const relay = () => cleanRelay(opts.relay != null && opts.relay !== '' ? opts.relay : info.relayDefault);
  // 2026-12-17 house rules: the host's "Allow banned cards": off for every new room, never saved with the options
  let hostHouse = false;

  view.classList.add('wide');
  view.innerHTML = `
    <div class="page-head">
      <div><div class="eyebrow">Multiplayer</div><h1>Play with friends</h1>
        <p>One of you hosts, the others join with a code. Everyone brings their own deck; an AI takes any empty seat, and more friends can come in to watch.</p></div>
      <div class="actions"><a class="btn" href="#/history">Your games</a><button type="button" class="btn" id="olLooks">Your look</button><div class="seg" role="tablist" aria-label="Host or join">
        <button type="button" role="tab" data-tab="host">Host a game</button><button type="button" role="tab" data-tab="join">Join a game</button><button type="button" role="tab" data-tab="friends" hidden>Friends</button></div></div>
    </div>
    <div id="olBody"></div>
    <details class="panel ol-settings" id="olConn"><summary><b>Connection settings</b> <span class="dim small">· only if friends can't connect</span></summary>
    <details class="ol-settings" id="olSettings">
      <summary><b>Relay server (optional)</b> <span class="dim small" id="olRelayState"></span></summary>
      <div class="ol-set-body">
        <label class="field">Relay server address
          <input type="url" id="olRelay" placeholder="wss://relay.example.org" spellcheck="false" autocomplete="off"></label>
        <p class="small dim" id="olRelayNote"></p>
        <div class="row"><button type="button" class="btn sm" id="olRelaySave">Save</button><button type="button" class="btn sm ghost" id="olRelayReset">Use the default</button></div>
      </div>
    </details>
    <details class="ol-settings" id="olTurn">
      <summary><b>Connection help (optional)</b> <span class="dim small" id="olTurnState"></span></summary>
      <div class="ol-set-body">
        <p class="small dim">${info.meeting ? 'Only for the backup way: when the meeting point can’t be reached, game codes connect you and your friends directly.' : 'Game codes connect you and your friends directly.'} Some networks block that. A TURN server then passes the traffic on; it can't read it. Only the host needs one, and it's only used when a direct connection fails.</p>
        <label class="field">TURN address<input type="text" id="olTurnUrl" placeholder="turn:turn.example.org:3478" spellcheck="false" autocomplete="off"></label>
        <label class="field">User name<input type="text" id="olTurnUser" spellcheck="false" autocomplete="off"></label>
        <label class="field">Password<input type="password" id="olTurnPass" autocomplete="off"></label>
        <p class="small dim" id="olTurnNote" aria-live="polite">Kept on this computer. Applies to friends who join from now on.</p>
        <div class="row"><button type="button" class="btn sm" id="olTurnSave">Save and test</button><button type="button" class="btn sm ghost" id="olTurnOff">Turn off</button></div>
      </div>
    </details>
    </details>`;
  const body = view.querySelector('#olBody');
  const $ = s => view.querySelector(s);
  $('#olLooks').onclick = () => openLooks('sleeve');   // fork
  const stopShort = autoShorten(view);

  try { info = { ...info, ...(await get('/api/online/info')) }; } catch (e) {
    // R15 screens-settings: "needs a newer server" only for a server without the route (404); a server that did not
    // answer (busy, restarting) says so and offers Try again (it read "needs a newer server: Can't reach the server")
    if (!view.isConnected) return stopShort;
    const old = e && e.kind === 'missing';
    body.innerHTML = `<div class="notice bad">${icon('warn')}<div>${old ? 'Play with friends needs a newer version of Nenuco.' : esc(e.message)}
      ${old ? '' : '<div style="margin-top:8px"><button type="button" class="btn sm" id="olRetry">Try again</button></div>'}</div></div>`;
    $('#olSettings').hidden = true;   // its buttons are wired only once the server has answered
    const retry = body.querySelector('#olRetry');
    if (retry) retry.onclick = () => window.dispatchEvent(new HashChangeEvent('hashchange'));   // the router draws this screen again
    return stopShort;
  }
  // R15 live-friends: a failed deck list (busy server) left an empty picker with no word why; now it says so + Try again
  let deckLoadFailed = false;
  try { deckList = await api.decks(); } catch { deckLoadFailed = true; }
  const deckRetryNote = () => deckLoadFailed
    ? `<p class="small ol-bad" style="margin-top:6px">Your decks could not be loaded. <button type="button" class="btn sm" data-deck-retry>Try again</button></p>` : '';
  body.addEventListener('click', async e => {
    const b = e.target.closest('[data-deck-retry]');
    if (!b) return;
    b.disabled = true;
    try { deckList = await api.decks(); deckLoadFailed = false; } catch { deckLoadFailed = true; }
    if (!alive) return;
    const sel = body.querySelector('#olDeck, #olGDeck');
    if (sel) sel.innerHTML = deckOptions(sel.id === 'olDeck' ? opts.deck || '' : opts.guestDeck || '');
    b.closest('p').outerHTML = deckRetryNote() || '<span></span>';
  });

  // ------------------------------------------------------------------ relay setting
  function renderRelay() {
    const r = relay();
    $('#olRelay').value = opts.relay != null ? opts.relay : '';
    $('#olRelay').placeholder = info.relayDefault || 'wss://relay.example.org';
    $('#olRelayState').textContent = r ? '· on' : '· not used';
    $('#olRelayNote').innerHTML = r
      ? `Online rooms go through <code>${esc(r)}</code>. The relay only passes messages between you and your friends; it never sees your deck files.`
      : 'No relay is set up, so online codes are off. Friends on the same home network (Wi-Fi) can still join with your address. Online codes will work once a relay address is filled in above or comes with an update.';
  }
  $('#olRelaySave').onclick = () => {
    const v = $('#olRelay').value.trim();
    if (v && !cleanRelay(v)) { toast('A relay address starts with wss:// (or ws:// for testing).', 'bad'); return; }
    opts.relay = v; saveOpts(opts); renderRelay(); renderTab(); toast(v ? 'Relay address saved' : 'Relay address cleared');
  };
  $('#olRelayReset').onclick = () => { delete opts.relay; saveOpts(opts); renderRelay(); renderTab(); };
  renderRelay();

  // ------------------------------------------------------------------ fork: TURN, for networks that block direct connections
  // The app's server forgets it when it closes, so this screen (every room starts here) hands it over each time.
  if ($('#olTurn')) {
    const t = opts.turn || {};
    $('#olTurnUrl').value = t.url || ''; $('#olTurnUser').value = t.user || ''; $('#olTurnPass').value = t.password || '';
    const turnState = () => { $('#olTurnState').textContent = opts.turn ? '· on' : '· not used'; };
    const turnSay = (text, bad) => { $('#olTurnNote').textContent = text; $('#olTurnNote').className = 'small ' + (bad ? 'ol-bad' : 'dim'); };
    const turnPost = async (what, value) => { const r = await post('/api/online/p2p/' + what, value); if (!r || r.ok === false) throw new Error((r && r.error) || 'That did not work.'); };
    turnState();
    if (opts.turn) turnPost('turn', opts.turn).catch(e => turnSay(e.message, true));
    $('#olTurnSave').onclick = async () => {
      const v = { url: $('#olTurnUrl').value.trim(), user: $('#olTurnUser').value.trim(), password: $('#olTurnPass').value.trim() };
      if (!v.url) { turnSay('Type the address first.', true); return; }
      $('#olTurnSave').disabled = true;
      turnSay('Testing…');
      try {
        await turnPost('turn', v);
        opts.turn = v; saveOpts(opts); turnState();
        await turnPost('turntest', {});
        turnSay('It works. Friends who join from now on can use it.');
      } catch (e) { turnSay(e.message, true); }
      if ($('#olTurnSave')) $('#olTurnSave').disabled = false;
    };
    $('#olTurnOff').onclick = () => { delete opts.turn; saveOpts(opts); turnState(); turnPost('turn', {}).then(() => turnSay('Off. Only direct connections are used.'), e => turnSay(e.message, true)); };
  }

  // ------------------------------------------------------------------ tabs
  const tabs = view.querySelectorAll('[data-tab]');
  // R18 lab (owner: screens reopen at the start): Host first on every visit; a room you are in still opens its own tab
  let tab = 'host';
  if (opts.tab) { delete opts.tab; saveOpts(opts); }
  const saved = (() => { try { return JSON.parse(sessionStorage.getItem(SESSION) || 'null'); } catch { return null; } })();
  if (saved && saved.url) tab = 'join';
  if (info.hosting) tab = 'host';
  // R22 p2p: an invite link opened in the phone app (#/online?join=ip:port/CODE, MainActivity) fills in Join
  if (params && params.join) {
    if (info.hosting || (saved && saved.url)) toast(info.hosting ? 'Close your room first, then join the other game.' : 'Leave this room first, then join the other game.');
    else { tab = 'join'; opts.join = String(params.join).slice(0, 200); saveOpts(opts); }
  }
  if (params && params.tab === 'join' && !info.hosting) tab = 'join';   // fork: Home's "Join a game"
  // fork: friends list and open tables, only in a build that has a meeting point
  let endFriends = null, takeInvite = '';
  if (info.meeting) {
    view.querySelector('[data-tab="friends"]').hidden = false;
    if (params && (params.tab === 'friends' || params.invite)) {
      if (info.hosting || lobby || (saved && saved.url)) { if (params.invite) toast(info.hosting ? 'Close your room first, then join the other game.' : 'Leave this room first, then join the other game.'); }
      else { tab = 'friends'; takeInvite = String(params.invite || ''); }
    }
  }
  const openFriends = () => friendsPage({ body, name: opts.name || '', setName: n => { opts.name = n; saveOpts(opts); }, deck: opts.deck || '', setDeck: v => { opts.deck = v; saveOpts(opts); },
    deckOptions, specOf, alive: () => alive && tab === 'friends' && !lobby, take: takeInvite, join: (code, err, button, stranger) => joinByCode(code, opts.name || 'Friend', err, button, false, stranger) });
  tabs.forEach(b => b.onclick = () => { if (lobby || (tab === 'host' && info.hosting)) { toast(tab === 'host' ? 'Close your room first.' : 'Leave the room first.'); return; } tab = b.dataset.tab; renderTab(); });
  function renderTab() {
    tabs.forEach(b => b.setAttribute('aria-selected', String(b.dataset.tab === tab)));
    clearInterval(poll); poll = 0;
    if (endFriends) { endFriends(); endFriends = null; }   // fork
    if (tab === 'friends' && !lobby) { withBrackets = true; endFriends = openFriends(); takeInvite = ''; }
    else if (tab === 'host') info.hosting ? hostLobby() : hostSetup();
    else if (lobby) guestLobbyView(); else joinSetup();
  }

  // fork: a game code (the host's K7QM-4TXP-9RBD) instead of an address or a 6-letter room code
  const gameCode = v => { const c = String(v || '').replace(/[\s-]/g, '').toUpperCase(); return /^[A-HJKMNP-TV-Z2-9]{12}$/.test(c) ? c : ''; };

  /** Connects by game code, then joins the room at this computer's end of the connection. */
  async function joinByCode(code, name, err, button, watch, stranger = false) {
    const say = (text, bad) => { err.innerHTML = bad ? `<div class="notice bad">${icon('warn')}<div>${esc(text)}</div></div>` : `<div class="row dim"><span class="spinner"></span> ${esc(text)}</div>`; };
    button.disabled = true;
    say('Finding your host…');
    try {
      let s = await post('/api/online/meet/join', { game: code, stranger });
      for (let i = 0; i < 100 && s && s.ok !== false; i++) {
        if (!alive || !err.isConnected) { post('/api/online/meet/leave', {}).catch(() => {}); return; }
        if (s.state === 'connected') { const t = guestTarget(s.invite, ''); startGuest(t.url, t.code, name, '', watch); return; }
        if (s.state === 'failed') break;
        await new Promise(done => setTimeout(done, 1000));
        s = await get('/api/online/meet/status');
      }
      say((s && s.error) || "Couldn't connect. Try again.", true);
    } catch (e) { say(e.message, true); }
    button.disabled = false;
  }

  // ------------------------------------------------------------------ deck picker (your own decks / precons)
  function deckOptions(selected, show) {
    const fits = v => !show || v === selected || show(v);   // fork: the bracket buttons above the list
    const mine = (deckList.mine || []).filter(isDeckFile).filter(f => fits('file:' + f));
    const pre = (deckList.precons || []).map(p => p.name || p).filter(n => fits('precon:' + n));
    return `<option value="">Choose a deck…</option>
      ${mine.length ? `<optgroup label="My decks">${mine.map(f => `<option value="file:${esc(f)}" ${selected === 'file:' + f ? 'selected' : ''}>${esc(deckTitle(f))}${bracketTag('file:' + f)}</option>`).join('')}</optgroup>` : ''}
      <optgroup label="Precons">${pre.map(n => `<option value="precon:${esc(n)}" ${selected === 'precon:' + n ? 'selected' : ''}>${esc(n)}${bracketTag('precon:' + n)}</option>`).join('')}</optgroup>`;
  }
  // fork: brackets while choosing a deck. Each deck in the list says its own ("Atraxa · B3"), the buttons show one bracket
  // only, and the line below compares the chosen deck with the bracket the host picked for the table.
  let withBrackets = false;   // Commander only
  function knownBracket(v) { const b = tileBracket(v); return b && b.applies !== false && !b.banned && b.bracket ? b : null; }
  function bracketTag(v) { const b = withBrackets && tileBracket(v); return !b ? '' : b.banned ? ' · banned cards' : knownBracket(v) ? ` · B${b.bracket}` : ''; }
  const BRACKETS = [[2, 'Battlecruiser'], [3, 'Clash'], [4, 'High-Power'], [5, 'Unlimited']];
  const clockOptions = now => [[0, 'Off'], [1, '1 minute'], [2, '2 minutes'], [3, '3 minutes'], [5, '5 minutes']].map(([v, l]) => `<option value="${v}" ${v === now ? 'selected' : ''}>${l}</option>`).join('');
  const bracketOptions = now => `<option value="0">Any bracket</option>${BRACKETS.map(([n, name]) => `<option value="${n}" ${now === n ? 'selected' : ''}>Bracket ${n} · ${name}</option>`).join('')}`;
  const bracketBox = '<div class="ol-brackets"><div class="seg" role="group" aria-label="Show decks of" data-br-pick></div><div class="small" data-br-note aria-live="polite"></div></div>';
  /** state() = {commander, table}: asked again on every paint. */
  function bracketPicker(sel, state) {
    const box = body.querySelector('.ol-brackets'), pick = box.querySelector('[data-br-pick]'), note = box.querySelector('[data-br-note]');
    let only = 0, drawn = '';
    const all = () => [...(deckList.mine || []).filter(isDeckFile).map(f => 'file:' + f), ...(deckList.precons || []).map(p => 'precon:' + (p.name || p))];
    const paintNote = () => {
      const { table } = state(), v = sel.value, b = withBrackets && v ? tileBracket(v) : null;
      note.innerHTML = !withBrackets || !v ? '' : b && b.banned ? 'Has banned cards: it needs the house rules.'
        : !knownBracket(v) ? '<span class="dim">No bracket known for this deck yet.</span>'
        : `${bracketBadge(b)} ${esc(b.name || '')} <span class="dim">(estimated)${b.gc ? ` · ${b.gc} Game Changer${b.gc === 1 ? '' : 's'}` : ''}</span>${!table ? ''
          : b.bracket > table ? ` · <b class="ol-over">stronger than this table (Bracket ${table})</b>` : b.bracket < table ? ` · below this table (Bracket ${table})` : ' · <span class="ol-fits">fits this table</span>'}`;
    };
    const paint = () => {
      withBrackets = state().commander;
      const n = [0, 0, 0, 0, 0, 0];
      if (withBrackets) for (const v of all()) { const b = knownBracket(v); if (b) n[b.bracket]++; }
      if (only && !n[only]) only = 0;
      const key = JSON.stringify([withBrackets, n, only, all().length, state().table]);
      if (key !== drawn) {
        drawn = key;
        pick.hidden = !withBrackets || !n.some(Boolean);
        pick.innerHTML = `<button type="button" data-b="0" aria-pressed="${!only}">All</button>` + BRACKETS.map(([b, name]) =>
          `<button type="button" data-b="${b}" aria-pressed="${only === b}" ${n[b] ? '' : 'disabled'} title="Bracket ${b} · ${name}: ${n[b]} deck${n[b] === 1 ? '' : 's'}">B${b}${state().table === b ? ' · table' : ''}</button>`).join('');
        pick.querySelectorAll('button').forEach(x => x.onclick = () => { only = +x.dataset.b; paint(); });
        const v = sel.value;
        sel.innerHTML = deckOptions(v, only ? x => knownBracket(x)?.bracket === only : null);
        sel.value = v;
      }
      paintNote();
    };
    const again = () => { if (sel.isConnected) paint(); else window.removeEventListener('brackets-ready', again); };
    window.addEventListener('brackets-ready', again);
    sel.addEventListener('change', paintNote);
    paint();
    ensureExtras();
    return paint;
  }
  const deckTitleOf = v => v.startsWith('file:') ? deckTitle(v.slice(5)) : v.slice(7);
  const specOf = v => v.startsWith('file:') ? { file: v.slice(5) } : v.startsWith('precon:') ? { precon: v.slice(7) } : null;

  // ------------------------------------------------------------------ host: set up the room
  // R15 acceptance: the four text inputs of this view (name, chat, join name, room code) carry type="text" so app.css styles them
  /** fork: a friends' game that stopped half-way (the app closed): the same room, seats and turn again. */
  async function offerSaved(box, now) {
    let s = null;
    try { s = (await get('/api/online/saved')).saved; } catch { /* an older server */ }
    if (!s || !alive || !box.isConnected) return;
    const day = new Date(s.savedAt), today = day.toDateString() === new Date().toDateString();
    box.innerHTML = `<section class="panel ol-saved"><div><h2>Continue your game</h2>
        <p class="small dim">Turn ${+s.turn} with ${esc(savedNames(s))} · saved ${today ? 'today' : esc(day.toLocaleDateString())} at ${esc(day.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }))}. It starts at the beginning of that turn. A new game with friends replaces it.</p>
        <div data-err></div></div>
      <div class="row"><button type="button" class="btn primary" data-go>${icon('play', 'sm')} Continue</button><button type="button" class="btn ghost" data-forget>Forget it</button></div></section>`;
    const go = box.querySelector('[data-go]'), err = box.querySelector('[data-err]');
    go.onclick = async () => {
      go.disabled = true;
      try {
        const r = await post('/api/online/resume', { lan: opts.lan !== false || opts.meet !== false, meet: opts.meet !== false, online: !!opts.online, internet: !!opts.internet, relay: relay() });
        if (!r || r.ok === false) throw new Error((r && r.error) || 'The game could not be opened.');
        info.hosting = true;
        if (alive) hostLobby(r);
      } catch (e) { err.innerHTML = `<p class="small ol-bad">${esc(e.message)}</p>`; go.disabled = false; }
    };
    box.querySelector('[data-forget]').onclick = async () => {
      if (!(await confirmDialog('Forget this game?', 'It can’t be continued after that.', 'Forget it', 'danger'))) return;
      try { await post('/api/online/saved', {}); box.innerHTML = ''; } catch (e) { toast(e.message, 'bad'); }
    };
    if (now) go.click();
  }

  /** fork: the room from last time: the same deck, seats and ways in, and the same game code for the friends who have it. */
  let lastNow = !!(params && params.last);   // Home's "Last room"
  function offerLast(box) {
    const l = opts.last;
    if (!l || !specOf(opts.deck || '') || !Array.isArray(opts.seats) || !opts.seats.length) { lastNow = false; return; }
    const ai = opts.seats.filter(k => k === 'ai').length, names = Array.isArray(l.names) ? l.names.filter(n => typeof n === 'string') : [];
    box.innerHTML = `<section class="panel ol-saved"><div><h2>Your last room</h2>
        <p class="small dim">${esc(deckTitleOf(opts.deck))}${names.length ? ` · with ${esc(names.join(', '))}` : ''}${ai ? ` · ${ai} AI` : ''}${opts.bracket ? ` · Bracket ${+opts.bracket}` : ''}${l.meet && opts.meet !== false ? '. The game code stays the same, so friends who have it just join again.' : '.'}</p></div>
      <div class="row"><button type="button" class="btn primary" data-last>${icon('users', 'sm')} Open it again</button></div></section>`;
    const b = box.querySelector('[data-last]');
    b.onclick = () => { b.disabled = true; again = true; body.querySelector('#olOpen').click(); again = false; setTimeout(() => { if (b.isConnected) b.disabled = false; }, 4000); };
    if (lastNow) { lastNow = false; b.click(); }
  }
  let again = false;   // the room is opened with "Open it again"
  /** Remembers the open room: its game code and who came. */
  function noteRoom(v) {
    const names = (v.seats || []).filter(s => s.kind === 'friend' && s.name).map(s => s.name).slice(0, 5), meet = (v.meet && v.meet.code) || '';
    const was = opts.last || {};
    if (v.strangers) { if (opts.last) { delete opts.last; saveOpts(opts); } return; }   // people from the open list know this code: the next room gets a new one
    if (v.resume || (was.meet === meet && (!names.length || String(was.names) === String(names)))) return;
    opts.last = { meet, names: names.length ? names : was.meet === meet ? was.names || [] : [] };
    saveOpts(opts);
  }

  if (params && params.again && !info.hosting) guest.again = true;
  let resumeNow = !!(params && params.resume);   // Home's "Continue"
  function hostSetup() {
    const fmt = opts.format === 'constructed' ? 'constructed' : 'commander';
    let seats = Array.isArray(opts.seats) && opts.seats.length ? opts.seats.slice(0, 5) : (fmt === 'commander' ? ['friend', 'friend', 'ai'] : ['friend']);
    const relayOn = !!relay();
    body.innerHTML = `<div id="olSaved"></div><div id="olLast"></div>
      ${!info.ready ? `<div class="notice">${icon('hourglass')}<div>The card database is still loading…</div></div>` : ''}
      <div class="ol-grid">
        <section class="panel" aria-labelledby="h-olh1">
          <div class="panel-title"><h2 id="h-olh1"><span class="step-num">1</span>Your table</h2>
            <div class="seg" role="group" aria-label="Format"><button type="button" data-fmt="commander">Commander</button><button type="button" data-fmt="constructed">Constructed</button></div></div>
          <label class="field">Your name<input type="text" id="olName" maxlength="24" value="${esc(opts.name || '')}" placeholder="Host"></label>
          <label class="field" style="margin-top:12px" id="olBracketRow">Table bracket<select id="olBracket" title="Everyone sees it while they choose a deck. Stronger decks are marked, not refused. AI seats bring a precon close to it">${bracketOptions(opts.bracket || 0)}</select></label><!-- fork -->
          <label class="field" style="margin-top:12px">Turn clock<select id="olClock" title="Everyone sees how long somebody is taking in this turn. It never ends a turn">${clockOptions(opts.clock || 0)}</select></label>
          <label class="field" style="margin-top:12px">Your deck<select id="olDeck">${deckOptions(opts.deck || '')}</select></label>${bracketBox}${deckRetryNote()}
          <div class="ol-seats" id="olSeats"></div>
          <div class="row" style="margin-top:10px"><button type="button" class="btn sm" id="olAddFriend">${icon('plus', 'sm')} Friend seat</button>
            <button type="button" class="btn sm" id="olAddAi">${icon('plus', 'sm')} AI seat</button><span class="dim small" id="olSeatNote"></span></div>
          <p class="small dim" style="margin-top:8px">You can change the seats in the room too. A friend who joins when no seat is free takes an AI's place.</p>
        </section>
        <section class="panel" aria-labelledby="h-olh2">
          <div class="panel-title"><h2 id="h-olh2"><span class="step-num">2</span>Where friends join from</h2></div>
          <label class="ol-check"><input type="checkbox" id="olMeet" ${opts.meet !== false ? 'checked' : ''}><span><b>Friends anywhere</b> · you get a game code; they type it in. ${info.meeting ? 'Nothing to set up: no open ports, no router settings. The game goes through this project’s server on Cloudflare, encrypted between you and your friends.' : 'Nothing to set up. The connection details are passed along, encrypted, by ntfy.sh (a free public service).'}</span></label>
          <details class="ol-more"><summary class="small">Other ways to join</summary>
          <label class="ol-check"><input type="checkbox" id="olLan" ${opts.lan !== false ? 'checked' : ''}><span><b>Home network</b> · friends on the same Wi-Fi or router. They type your address (shown after you open the room).</span></label>
          <label class="ol-check"><input type="checkbox" id="olOnline" ${relayOn && opts.online !== false ? 'checked' : ''} ${relayOn ? '' : 'disabled'}><span><b>Online</b> · friends anywhere, with just the room code. ${relayOn ? 'Goes through the relay; no port forwarding.' : '<span class="ol-off">Off: no relay server is set up (see Online rooms below).</span>'}</span></label>
          <label class="ol-check"><input type="checkbox" id="olNet" ${opts.internet ? 'checked' : ''}><span><b>Let friends join over the internet</b> · your router lets friends anywhere in with an invite (address and code). Nothing to set up in the router if it allows it.</span></label>
          </details>
          <div class="divider"></div>
          <label class="ol-check"><input type="checkbox" id="olStrict" ${opts.strict ? 'checked' : ''}><span><b>Only format-legal decks</b> · otherwise friends' decks that break the format's rules are allowed and marked.</span></label>
          <label class="ol-check"><input type="checkbox" id="olHouse" ${hostHouse ? 'checked' : ''}><span><b>House rules: Allow banned cards</b> · everyone's own deck may use cards from the banned list (Rule 0). Friends see it in the lobby before they ready up. AI seats keep legal decks. Off again for every new room.</span></label><!-- 2026-12-17: only the host sets it; never saved -->
          <div class="row" style="margin-top:12px"><span class="small dim">AI difficulty</span>
            <div class="seg" role="group" aria-label="AI difficulty"><button type="button" data-ai="std">Standard</button><button type="button" data-ai="strong" title="Forge's look-ahead AI: finds better lines, takes longer to act">Strong</button></div></div><!-- R19 screens: same tooltip as Play setup -->
          <p class="small dim" style="margin-top:14px">Keep Nenuco open until the game ends. If it closes, you can continue from the last turn. Your ${onAndroid() ? 'phone' : DEV} runs it. If a friend drops, the game waits; at the table you can let the AI play for them until they're back.</p>
          <div class="row" style="margin-top:16px"><button type="button" class="btn primary" id="olOpen">${icon('users', 'sm')} Open the room</button></div>
          <div id="olHostErr" style="margin-top:12px"></div>
        </section>
      </div>`;
    offerSaved(body.querySelector('#olSaved'), resumeNow);   // fork
    resumeNow = false;
    const fmtBtns = body.querySelectorAll('[data-fmt]');
    let format = fmt, strong = !!opts.strongAi;
    const paintFmt = () => fmtBtns.forEach(b => b.setAttribute('aria-pressed', String(b.dataset.fmt === format)));
    fmtBtns.forEach(b => b.onclick = () => { format = b.dataset.fmt; paintFmt(); paintBrackets(); });
    paintFmt();
    const brSel = body.querySelector('#olBracket');   // fork
    const repaintDecks = bracketPicker(body.querySelector('#olDeck'), () => ({ commander: format === 'commander', table: +brSel.value }));
    function paintBrackets() { body.querySelector('#olBracketRow').hidden = format !== 'commander'; repaintDecks(); }
    brSel.onchange = paintBrackets;
    paintBrackets();
    const aiBtns = body.querySelectorAll('[data-ai]');
    const paintAi = () => aiBtns.forEach(b => b.setAttribute('aria-pressed', String((b.dataset.ai === 'strong') === strong)));
    aiBtns.forEach(b => b.onclick = () => { strong = b.dataset.ai === 'strong'; paintAi(); });
    paintAi();
    function paintSeats() {
      const el = body.querySelector('#olSeats');
      el.innerHTML = `<div class="ol-seat ol-me"><span class="ol-num">1</span><span class="ol-who">You</span><span class="dim small">host</span></div>`
        + seats.map((k, i) => `<div class="ol-seat"><span class="ol-num">${i + 2}</span>
            <div class="seg" role="group" aria-label="Seat ${i + 2}"><button type="button" data-k="friend" data-i="${i}" aria-pressed="${k === 'friend'}">${icon('users', 'sm')} Friend</button><button type="button" data-k="ai" data-i="${i}" aria-pressed="${k === 'ai'}">AI</button></div>
            <span class="dim small">${k === 'ai' ? 'Random precon' : 'Brings their own deck'}</span>
            <button type="button" class="btn sm ghost" data-rm="${i}" aria-label="Remove seat ${i + 2}" ${seats.length <= 1 ? 'disabled' : ''}>${icon('close', 'sm')}</button></div>`).join('');
      el.querySelectorAll('[data-k]').forEach(b => b.onclick = () => { seats[+b.dataset.i] = b.dataset.k; paintSeats(); });
      el.querySelectorAll('[data-rm]').forEach(b => b.onclick = () => { seats.splice(+b.dataset.rm, 1); paintSeats(); });
      const friends = seats.filter(k => k === 'friend').length;
      body.querySelector('#olSeatNote').textContent = `${seats.length + 1} players · ${friends} friend${friends === 1 ? '' : 's'}`;
      body.querySelector('#olAddFriend').disabled = body.querySelector('#olAddAi').disabled = seats.length >= 5;
    }
    body.querySelector('#olAddFriend').onclick = () => { if (seats.length < 5) seats.push('friend'); paintSeats(); };
    body.querySelector('#olAddAi').onclick = () => { if (seats.length < 5) seats.push('ai'); paintSeats(); };
    paintSeats();
    body.querySelector('#olOpen').onclick = async () => {
      const deck = body.querySelector('#olDeck').value;
      const err = body.querySelector('#olHostErr');
      err.innerHTML = '';
      if (!specOf(deck)) { err.innerHTML = `<div class="notice bad">${icon('warn')}<div>Pick your deck first.</div></div>`; return; }
      const lan = body.querySelector('#olLan').checked, online = body.querySelector('#olOnline').checked, internet = body.querySelector('#olNet').checked;   // R16 upnp
      const meet = !!body.querySelector('#olMeet')?.checked;   // fork: game codes
      if (!meet && !lan && !online && !internet) { err.innerHTML = `<div class="notice bad">${icon('warn')}<div>Choose at least one way for friends to join.</div></div>`; return; }
      Object.assign(opts, { name: body.querySelector('#olName').value.trim(), format, deck, bracket: +brSel.value, clock: +body.querySelector('#olClock').value, seats, lan, online, internet, meet, strict: body.querySelector('#olStrict').checked, strongAi: strong });
      saveOpts(opts);
      hostHouse = format !== 'constructed' && body.querySelector('#olHouse').checked;   // 2026-12-17: not saved with opts
      const btn = body.querySelector('#olOpen'), same = again && opts.last && opts.last.meet || '';
      btn.disabled = true; btn.innerHTML = '<span class="spinner"></span> Opening…';
      try {
        const r = await post('/api/online/host', { name: opts.name || 'Host', format, deck: specOf(deck), bracket: opts.bracket, clock: opts.clock, seats: seats.map(k => k === 'ai' ? { kind: 'ai', deck: { random: true } } : { kind: 'friend' }),
          lan: lan || meet, online, internet, meet, relay: relay(), strict: opts.strict, strongAi: strong, houseRules: hostHouse, meetCode: same });
        if (!r || r.ok === false) throw new Error((r && r.error) || 'The room could not be opened.');
        info.hosting = true;
        if (alive) hostLobby(r);
      } catch (e) {
        err.innerHTML = `<div class="notice bad">${icon('warn')}<div>${esc(e.message)}</div></div>`;
        btn.disabled = false; btn.innerHTML = `${icon('users', 'sm')} Open the room`;
      }
    };
    offerLast(body.querySelector('#olLast'));   // fork
  }

  // ------------------------------------------------------------------ host: the lobby
  /** R21 connect: the home-network link as a QR code. A phone camera opens it (join.html, no app needed); the phone app's Join takes the same link pasted. */
  function lanQr(link) {
    if (!link) return '';
    try { return `<div class="ol-qr" title="Scan with a phone on the same Wi-Fi">${qrSvg(link, { ecl: 'M', size: 132, label: 'QR code: ' + link })}<span class="tiny dim">Scan with a phone</span></div>`; }
    catch { return ''; }
  }

  function hostLobby(first) {
    hostMusic().catch(() => {});   // fork
    body.innerHTML = `
      <div class="ol-grid">
        <section class="panel ol-room" aria-labelledby="h-olroom">
          <div class="panel-title"><h2 id="h-olroom">Your room</h2><span class="chip" id="olFmt"></span></div>
          <label class="row ol-table-br" id="olBrLive" hidden><b>Table bracket</b><select id="olBrSel">${bracketOptions(0)}</select><span class="small dim">everyone sees it while choosing a deck</span></label><!-- fork -->
          <label class="row ol-table-br"><b>Turn clock</b><select id="olClockSel">${clockOptions(0)}</select><span class="small dim">shows how long each turn takes; it never ends one</span></label>
          <label class="ol-check ol-house"><input type="checkbox" id="olHouseLive"><span><b>House rules: Allow banned cards</b> · friends see it in the lobby; changing it asks everyone to ready up again.</span></label><!-- 2026-12-17 -->
          <div class="ol-code-wrap"><div class="ol-code-label" id="olCodeLabel">Room code</div><div class="ol-code" id="olCode">······</div>
            <button type="button" class="btn sm ph-only m-share-code" id="olShare">${icon('external', 'sm')} Share invite</button></div><!-- R29 screens: phone only -->
          <div id="olMeetNote"></div>
          <details class="ol-more" id="olMore"><summary class="small">Other ways to join</summary>
          <div id="olWhere"></div>
          <div class="ol-where" id="olCodes" hidden></div><!-- fork: its own box, so a repaint never clears a pasted code -->
          </details>
        </section>
        <section class="panel" aria-labelledby="h-olseats">
          <div class="panel-title"><h2 id="h-olseats">At the table</h2><span class="dim small" id="olReadyNote"></span></div>
          <div class="ol-list" id="olList"></div>
          <div class="row ol-seatbar" id="olSeatBar"><button type="button" class="btn sm" data-add="friend">${icon('plus', 'sm')} Friend seat</button><button type="button" class="btn sm" data-add="ai">${icon('plus', 'sm')} AI seat</button><span class="dim small" id="olSeatCount"></span></div>
          <div id="olWatchers"></div><!-- fork: who watches -->
          <div id="olFriends"></div><!-- fork: invites, and who asks at the door -->
          <div id="olHDeck" class="ol-hdeck"><!-- fork: the host's deck, while the room is open -->
            <label class="field">Your deck<select id="olHDeckSel">${deckOptions(opts.deck || '')}</select></label>${bracketBox}
            <div class="row" style="margin-top:8px"><button type="button" class="btn sm ghost" id="olHEdit" title="Opens it in the Deck Lab. Your room stays open.">${icon('lab', 'sm')} Edit this deck</button><span class="small ol-bad" id="olHDeckErr" role="status"></span></div></div>
          <div class="row ol-startrow" style="margin-top:16px">
            <button type="button" class="btn primary" id="olStart">${icon('play', 'sm')} Start the game</button>
            <button type="button" class="btn" id="olBack" hidden>${icon('swords', 'sm')} Back to the game</button>
            <span class="spacer"></span>
            <button type="button" class="btn danger" id="olClose">${icon('close', 'sm')} Close the room</button></div>
          <div id="olStartErr" style="margin-top:12px"></div>
          <div class="divider"></div>
          <div id="olChat"></div>
        </section>
      </div>`;
    // R29 screens (M11): on a phone Start / Close sit in a bar pinned to the bottom of the screen (mobile.css .ol-startrow)
    if (onPhone()) { body.append(body.querySelector('.ol-startrow'), body.querySelector('#olStartErr')); const m = document.getElementById('main'); if (m) m.scrollTop = 0; }   // the room code first
    let shareWhat = null;   // R29 screens: what "Share invite" sends (phone)
    body.querySelector('#olShare').onclick = async () => {
      if (!shareWhat) return;
      const lines = [`Join my Nenuco game: room ${shareWhat.code}`];
      if (shareWhat.online) lines.push(`Online: type the code ${shareWhat.code} in Play with friends › Join.`);
      if (shareWhat.invite) lines.push(`Same Wi-Fi: ${shareWhat.invite}`);
      if (shareWhat.link) lines.push(`Without the app: ${shareWhat.link}`);
      const text = lines.join('\n');
      const host = window.ProliferateHost;
      try {
        if (host && typeof host.share === 'function') { host.share('Nenuco invite', text); return; }
        if (navigator.share) { await navigator.share({ title: 'Nenuco invite', text }); return; }
        await navigator.clipboard.writeText(text); toast('Invite copied');
      } catch (e) { if (!e || e.name !== 'AbortError') toast('Could not share: copy the code instead.', 'bad'); }
    };
    hostCodes(body.querySelector('#olCodes'));
    const setFriends = info.meeting ? hostFriends(body.querySelector('#olFriends'), opts.name || 'Host', () => alive) : null;   // fork
    const chat = chatBox(body.querySelector('#olChat'), text => post('/api/online/chat', { text }).then(paint).catch(e => toast(e.message, 'bad')));
    // fork: seats while the room is open: the number of AIs, who has a seat and who watches
    const seatCall = async (path, req) => {
      try { const r = await post('/api/online/' + path, req); if (!r || r.ok === false) throw new Error((r && r.error) || 'The seats could not be changed.'); paint(r); return true; }
      catch (e) { toast(e.message, 'bad'); refresh(); return false; }
    };
    const kick = async b => {
      // R15 live-friends (M4): a player in the game can be removed too (their seat concedes): an idle friend no longer stalls everyone
      const inGame = b.dataset.ingame === '1';
      if (!(await confirmDialog(inGame ? 'Remove this player from the game?' : 'Remove this player?',
        inGame ? 'Their seat concedes and the game goes on without them. They can join your next game with the code.' : 'They leave the room and can join again with the code.',
        inGame ? 'Remove from the game' : 'Remove', 'danger'))) return;
      try { paint(await post('/api/online/kick', { id: b.dataset.kick })); } catch (e) { toast(e.message, 'bad'); }
    };
    body.querySelector('#olSeatBar').onclick = e => { const b = e.target.closest('[data-add]'); if (b) seatCall('seats', { op: 'add', kind: b.dataset.add }); };
    for (const id of ['#olList', '#olWatchers']) body.querySelector(id).addEventListener('click', e => {
      const b = e.target.closest('button');
      if (!b) return;
      if (b.dataset.kick) kick(b);
      else if (b.dataset.seat) seatCall('seats', b.dataset.to === 'remove' ? { op: 'remove', seat: +b.dataset.seat } : { op: 'set', seat: +b.dataset.seat, kind: b.dataset.to });
      else if (b.dataset.move) seatCall('watch', { id: b.dataset.move, watch: b.dataset.watch === '1' });
    });
    let lastSeats = '', resuming = false, table = 0, commander = opts.format !== 'constructed';
    // fork: another deck, or the same one edited, without closing the room
    const deckSel = body.querySelector('#olHDeckSel'), deckErr = body.querySelector('#olHDeckErr');
    const paintDeck = bracketPicker(deckSel, () => ({ commander, table }));
    const setDeck = async () => {
      if (!specOf(deckSel.value)) { deckSel.value = opts.deck || ''; return; }
      deckErr.textContent = '';
      try {
        const r = await post('/api/online/deck', { deck: specOf(deckSel.value) });
        if (!r || r.ok === false) throw new Error((r && r.error) || 'That deck could not be used.');
        opts.deck = deckSel.value; saveOpts(opts);
        if (r.changed) toast(`You play ${r.changed} now`, 'good');
        paint(r);
      } catch (e) { deckErr.textContent = e.message; }
    };
    deckSel.addEventListener('change', setDeck);
    body.querySelector('#olHEdit').onclick = () => editDeck(deckSel.value);
    if (!first && specOf(opts.deck || '')?.file) setDeck();   // back from the Deck Lab: the list as it is now
    function paint(v) {
      noteRoom(v);   // fork
      if (!alive || !v) return;
      if (!v.hosting) { info.hosting = false; renderTab(); return; }
      const game = v.meet && v.meet.code;   // fork: the game code is what friends type
      body.querySelector('#olCode').textContent = game || v.code;
      body.querySelector('#olCode').classList.toggle('game', !!game);
      body.querySelector('#olCodeLabel').textContent = game ? 'Game code' : 'Room code';
      const note = !game ? '' : `<div class="row" style="margin:6px 0"><button type="button" class="btn sm" data-game="${esc(game)}">Copy game code</button></div>
        <p class="small dim">${v.meet.status === 'ready' ? 'Friends type this in <b>Play with friends › Join</b>. Keep it between friends.' : 'Connecting to the game code service… If this stays, use <b>Other ways to join</b>.'}</p>`;
      const gameBox = body.querySelector('#olMeetNote');
      if (gameBox.dataset.html !== note) {
        gameBox.dataset.html = note; gameBox.innerHTML = note;
        const b = gameBox.querySelector('[data-game]');
        if (b) b.onclick = () => navigator.clipboard.writeText(b.dataset.game).then(() => toast('Copied'), () => toast('Select it and press Ctrl+C', 'bad'));
      }
      if (!game && !(v.online && v.online.enabled) && !body.querySelector('#olMore').dataset.seen) { body.querySelector('#olMore').open = true; }   // the only ways in are in there
      body.querySelector('#olMore').dataset.seen = '1';
      body.querySelector('#olFmt').textContent = v.format === 'constructed' ? 'Constructed' : 'Commander';
      {   // fork: the turn clock, live (also during a game)
        const s = body.querySelector('#olClockSel');
        if (document.activeElement !== s) s.value = String(v.clock || 0);
        s.onchange = async () => {
          const n = +s.value;
          s.blur();
          try { const r = await post('/api/online/clock', { clock: n }); if (!r || r.ok === false) throw new Error((r && r.error) || 'The clock could not be changed.'); opts.clock = n; saveOpts(opts); paint(r); }
          catch (e) { toast(e.message, 'bad'); refresh(); }
        };
      }
      {   // fork: the table's bracket, live
        const row = body.querySelector('#olBrLive'), s = body.querySelector('#olBrSel');
        row.hidden = v.format === 'constructed' || !!v.resume;
        s.disabled = !!v.started;
        if (document.activeElement !== s) s.value = String(v.bracket || 0);
        tableBr = v.bracket || 0;
        if (table !== tableBr || commander !== (v.format !== 'constructed')) { table = tableBr; commander = v.format !== 'constructed'; paintDeck(); }
        body.querySelector('#olHDeck').hidden = !!v.started || !!v.resume;
        s.onchange = async () => {
          const n = +s.value;
          s.blur();
          try { const r = await post('/api/online/bracket', { bracket: n }); if (!r || r.ok === false) throw new Error((r && r.error) || 'The bracket could not be changed.'); opts.bracket = n; saveOpts(opts); paint(r); }
          catch (e) { toast(e.message, 'bad'); refresh(); }
        };
      }
      { // 2026-12-17 house rules: the host's switch, live (re-sends the room with the same settings)
        const hl = body.querySelector('#olHouseLive');
        hostHouse = !!v.houseRules;
        hl.checked = hostHouse;
        hl.closest('label').hidden = v.format === 'constructed' || !!v.resume;
        hl.disabled = !!v.started;
        hl.onchange = async () => {
          hl.disabled = true;
          try {
            const r = await post('/api/online/host', { name: opts.name || 'Host', format: opts.format || v.format, deck: specOf(opts.deck),
              keepSeats: true, seats: (opts.seats || []).map(k => k === 'ai' ? { kind: 'ai', deck: { random: true } } : { kind: 'friend' }),
              lan: opts.lan !== false || opts.meet !== false, meet: opts.meet !== false, online: !!opts.online, internet: !!opts.internet, relay: relay(), strict: !!opts.strict, strongAi: !!opts.strongAi, houseRules: hl.checked });
            if (!r || r.ok === false) throw new Error((r && r.error) || 'The room could not be changed.');
            paint(r);
          } catch (e) { toast(e.message, 'bad'); hl.checked = hostHouse; }
          hl.disabled = false;
        };
      }
      const w = [];
      if (v.lan && v.lan.enabled) {
        if (v.lan.error) w.push(`<div class="notice bad">${icon('warn')}<div>${esc(v.lan.error)}</div></div>`);
        else if (v.lan.invite) w.push(`<div class="ol-where"><div class="ol-where-h">${icon('home', 'sm')} Home network</div>
            ${lanQr(v.lan.link)}<div class="ol-copy"><code>${esc(v.lan.invite)}</code><button type="button" class="btn sm" data-copy="${esc(v.lan.invite)}">Copy</button></div>
            <p class="small dim ol-lan-help">${v.lan.discovery === 'on' ? 'Friends on your Wi-Fi see this game under <b>Play with friends › Join › Games on your Wi-Fi</b> and join with one tap, or type this invite there' : 'Friends on your Wi-Fi type this in <b>Play with friends › Join</b>'}, on a PC or in the Nenuco phone app. Without Nenuco they can open <code>${esc(v.lan.link)}</code> in a browser${v.lan.link ? ', or scan the QR code with a phone camera' : ''}.
            ${(v.lan.addresses || []).length > 1 ? `Other addresses of this ${onAndroid() ? 'phone' : 'PC'}: ${v.lan.addresses.slice(1).map(a => `<code>${esc(a)}</code>`).join(' ')}.` : ''}
            ${onAndroid() ? 'Your friends must be on the same Wi-Fi as this phone.' : (document.documentElement.classList.contains('mac') ? 'Your Mac may ask whether Nenuco may find devices on your local network: allow it.' : 'Windows may ask whether Nenuco may use the network: allow it on <b>private</b> networks.')}</p></div>`);
        else w.push(`<div class="notice">${icon('warn')}<div>This ${onAndroid() ? 'phone' : 'PC'} has no home-network address right now. Is it connected to Wi-Fi${onAndroid() ? '' : ' or a router'}?</div></div>`);
        // R15 live-friends (S8): Tailscale addresses (100.x) are not "home network" to Java, so they were never shown
        // (only while the friends' port listens on every network card: a failed port or a 127.0.0.1-only test bind can't be reached)
        const ts = v.lan.listening && !v.lan.error && (info.bind === '0.0.0.0' || info.bind === '::') ? (info.tailscale || [])[0] : '';
        if (ts) {
          const inv = `${ts}:${v.lan.port || info.lanPort}/${v.code}`;
          w.push(`<div class="ol-where ol-ts"><div class="ol-where-h">${icon('external', 'sm')} Tailscale</div>
            <div class="ol-copy"><code>${esc(inv)}</code><button type="button" class="btn sm" data-copy="${esc(inv)}">Copy</button></div>
            <p class="small dim">Friends in another house who share your Tailscale network join with this.${onAndroid() ? '' : (document.documentElement.classList.contains('mac') ? " If they can't connect, check that your Mac's firewall (System Settings > Network > Firewall) lets Nenuco's Java accept connections." : " If they can't connect, allow Nenuco's Java on <b>public</b> networks in Windows Firewall.")}</p></div>`);
        } else if (!(v.online && v.online.enabled) && !(v.internet && v.internet.enabled)) {
          w.push(`<p class="small dim ol-ts">Friends in another house? Until online codes are set up, both of you can install Tailscale (free, tailscale.com); its address (100.x.x.x) then shows here.</p>`);
        }
      }
      if (v.online && v.online.enabled) {
        const st = v.online.status;
        w.push(`<div class="ol-where"><div class="ol-where-h">${icon('external', 'sm')} Online</div>
          ${st === 'ready' ? `<div class="ol-copy"><code>${esc(v.code)}</code><button type="button" class="btn sm" data-copy="${esc(v.code)}">Copy</button></div>
              <p class="small dim">Friends anywhere type this code in <b>Play with friends › Join</b>.</p>`
            : `<p class="small ${st === 'error' ? 'ol-bad' : 'dim'}">${st === 'connecting' ? '<span class="spinner"></span> ' : ''}${esc(v.online.error || (st === 'connecting' ? 'Connecting to the relay…' : 'Online is off.'))}</p>`}</div>`);
      }
      if (v.internet) w.push(internetBlock(v));   // R16 upnp
      body.querySelector('#olCodes').hidden = !(v.lan && v.lan.enabled && v.lan.listening);
      const where = body.querySelector('#olWhere');
      const html = w.join('');
      if (where.dataset.html !== html) {
        where.dataset.html = html; where.innerHTML = html;
        where.querySelectorAll('[data-copy]').forEach(b => b.onclick = () => navigator.clipboard.writeText(b.dataset.copy).then(() => toast('Copied'), () => toast('Select it and press Ctrl+C', 'bad')));
        // R16 upnp: the internet switch (and Try again) while the room is open
        const setNet = async on => {
          where.querySelectorAll('[data-net], [data-net-retry]').forEach(x => { x.disabled = true; });
          opts.internet = on; saveOpts(opts);
          try { paint(await post('/api/online/internet', { on })); } catch (e) { toast(e.message, 'bad'); refresh(); }
        };
        const sw = where.querySelector('[data-net]');
        if (sw) sw.onchange = () => setNet(sw.checked);
        const again = where.querySelector('[data-net-retry]');
        if (again) again.onclick = () => setNet(true);
      }
      const fixed = !!v.started || !!v.resume, watchers = v.watchers || [];   // fixed: the seats stay as they are now
      const sj = JSON.stringify([v.seats, v.bracket, !!v.resume, fixed, watchers]);
      if (sj !== lastSeats) {
        lastSeats = sj;
        const others = v.seats.length - 1, held = body.contains(document.activeElement) && document.activeElement.dataset.seat ? document.activeElement : null;
        body.querySelector('#olList').innerHTML = v.seats.map(s => seatRow(v.resume && s.kind === 'friend' ? { ...s, back: !!s.connected } : s, fixed ? '' : seatTools(s, others))).join('');
        if (held) body.querySelector(`[data-seat="${held.dataset.seat}"]`)?.focus();
        body.querySelector('#olWatchers').innerHTML = !watchers.length ? '' : `<div class="ol-watch-h"><b>Watching</b> <span class="dim small">they see the boards, never a hand, and can ping</span></div>
          <div class="ol-list">${watchers.map(w => `<div class="ol-row ol-watch-row"><span class="ol-face" aria-hidden="true" data-who="${esc(w.name)}">${seatFace(w.name, false)}</span>
            <div class="ol-main"><div class="ol-who"><span translate="no">${esc(w.name)}</span></div></div>
            <div class="ol-tools">${fixed ? '' : `<button type="button" class="btn sm" data-move="${esc(w.id)}" data-watch="0">Give a seat</button>`}</div>
            <button type="button" class="btn sm ghost" data-kick="${esc(w.id)}" data-ingame="0" aria-label="Remove ${esc(w.name)}">${icon('close', 'sm')}</button></div>`).join('')}</div>`;
        body.querySelector('#olSeatBar').hidden = fixed;
        body.querySelectorAll('[data-add]').forEach(b => { b.disabled = v.seats.length >= (v.maxSeats || 6); });
        const ais = v.seats.filter(s => s.kind === 'ai').length;
        body.querySelector('#olSeatCount').textContent = `${v.seats.length} players · ${ais} AI`;
        if (!fixed) {   // the room opens like this next time
          const kinds = v.seats.slice(1).map(s => s.kind === 'ai' ? 'ai' : 'friend');
          if (String(kinds) !== String(opts.seats)) { opts.seats = kinds; saveOpts(opts); }
        }
      }
      const friends = v.seats.filter(s => s.kind === 'friend'), open = v.seats.filter(s => s.kind === 'open').length;
      const notReady = friends.filter(s => !s.ready).length;
      body.querySelector('#olReadyNote').textContent = `${friends.length} joined${open ? ` · ${open} open (AI if nobody comes)` : ''}${notReady ? ` · ${notReady} not ready` : ''}`;
      if (v.resume) body.querySelector('#olReadyNote').textContent = `Turn ${v.resume.turn} · ${friends.filter(s => s.connected).length} of ${friends.length} back`;   // fork
      const startText = v.resume ? 'Continue the game' : 'Start the game', startBtn = body.querySelector('#olStart');
      if (startBtn.dataset.text !== startText) { startBtn.dataset.text = startText; startBtn.innerHTML = `${icon('play', 'sm')} ${startText}`; }
      resuming = !!v.resume;
      startBtn.hidden = !!v.started;
      shareWhat = { code: game || v.code, invite: (v.lan && v.lan.invite) || (v.internet && v.internet.invite) || '', link: (v.lan && v.lan.link) || '', online: !!(v.online && v.online.enabled && v.online.status === 'ready') };
      body.querySelector('#olBack').hidden = !v.started;
      if (setFriends) setFriends(v);   // fork
      chat.set(v.chat || []);
    }
    async function refresh() { try { paint(await get('/api/online/lobby')); } catch { /* next poll */ } }
    /**
     * R16 upnp: "Let friends join over the internet". The router forwards the friends' port (UPnP / NAT-PMP, Upnp.java);
     * the invite is address:port/CODE, joined like a home-network address. Plain words for each outcome.
     */
    function internetBlock(v) {
      const n = v.internet, on = !!n.enabled, st = on ? n.status : 'off', port = n.port || info.lanPort;
      const sw = `<label class="ol-check"><input type="checkbox" data-net ${on ? 'checked' : ''}><span><b>Let friends join over the internet</b>${on ? '' : ' · your router lets friends anywhere in with an invite.'}</span></label>`;
      const retry = '<div class="row" style="margin-top:8px"><button type="button" class="btn sm" data-net-retry>Try again</button></div>';
      let inner = '';
      if (st === 'opening') inner = `<p class="small ol-net-note"><span class="spinner"></span><span>Asking your router to let friends in…</span></p>`;   // R17 finish: aligned like the notes below
      else if (st === 'ready' && n.invite) inner = `<div class="ol-copy"><code>${esc(n.invite)}</code><button type="button" class="btn sm" data-copy="${esc(n.invite)}">Copy</button></div>
          <p class="small dim">Friends can join with this invite: they paste it in <b>Play with friends › Join</b>. Without Nenuco they can open <code>${esc(n.link)}</code> in a browser.
          ${onAndroid() ? '' : (document.documentElement.classList.contains('mac') ? 'The first time, your Mac may ask whether Nenuco may use the network: allow it.' : 'The first time, Windows may ask whether Nenuco may use the network: allow it.')}</p>`;
      // R17 finish: these three are advice, not failures of the app: dim text with a warn icon instead of red
      else if (st === 'refused') inner = `<p class="small ol-net-note">${icon('warn', 'sm')}<span>Your router didn't allow it. Turn on UPnP in your router, forward port ${esc(String(port))}, or use Tailscale.</span></p>${retry}`;
      else if (st === 'noRouter') inner = `<p class="small ol-net-note">${icon('warn', 'sm')}<span>Your router didn't answer, so friends can't reach this ${onAndroid() ? 'phone' : DEV} directly. Turn on UPnP in your router, forward port ${esc(String(port))}, or use Tailscale.</span></p>${retry}`;
      else if (st === 'shared') inner = `<p class="small ol-net-note">${icon('warn', 'sm')}<span>Your internet provider shares your address, so friends can't reach this ${onAndroid() ? 'phone' : DEV} directly. Use Tailscale, or online room codes once they're available.</span></p>`;
      else if (st === 'error') inner = `<p class="small ol-bad">${esc(n.error || "The friends' port could not open.")}</p>${retry}`;
      return `<div class="ol-where"><div class="ol-where-h">${icon('external', 'sm')} Internet</div>${sw}${inner}</div>`;
    }
    body.querySelector('#olStart').onclick = async () => {
      const err = body.querySelector('#olStartErr');
      err.innerHTML = '';
      const go = async force => {
        const g = await gameState();
        if (g.kind === 'running' && !(await confirmDialog('End the current game?', `A game is in progress on this ${onAndroid() ? 'phone' : DEV}. Starting the room's game ends it.`, 'End it and start', 'danger'))) return;
        const r = await post('/api/online/start', { force });
        if (r && r.notReady && !force) {
          if (await confirmDialog(resuming ? 'Continue without them?' : 'Start anyway?', resuming ? `${r.error} An AI plays for them from here.` : `${r.error} An AI takes the seats of friends who aren't ready.`, resuming ? 'Continue' : 'Start anyway')) return go(true);
          return;
        }
        if (!r || r.ok === false || !r.ws) throw new Error((r && r.error) || 'The game did not start.');
        paint(r);
        await mountGame(r.ws);
        gameState().catch(() => {});   // R15 live-friends: remembers this game's socket for Back to the game / Rejoin (lastWs)
      };
      try { await go(false); } catch (e) { err.innerHTML = `<div class="notice bad">${icon('warn')}<div>${esc(e.message)}</div></div>`; }
    };
    // R15 live-friends: ask the server first: lastWs() fell back to the default port (ws://127.0.0.1:7779/) because the
    // room's game was never remembered, so on another port "Back to the game" hung at "Connecting…"
    body.querySelector('#olBack').onclick = async () => { await gameState().catch(() => null); mountGame(lastWs()); };
    body.querySelector('#olClose').onclick = async () => {
      const v = await get('/api/online/lobby').catch(() => null);
      const text = v && v.started ? 'The game with your friends ends too.' : 'Friends in the lobby are told the room closed.';
      if (!(await confirmDialog('Close the room?', text, 'Close the room', 'danger'))) return;
      try { await post('/api/online/stop', {}); } catch (e) { toast(e.message, 'bad'); }
      endMusic();   // fork
      info.hosting = false; renderTab();
    };
    if (first) paint(first);
    refresh();
    poll = setInterval(() => { if (!document.hidden && !gameMounted()) refresh(); }, 1500);
  }

  let tableBr = 0;   // fork: the bracket of the room on screen (0 = any)
  const seatFace = (who, mine) => faceHtml(who, mine) || esc(who.slice(0, 1).toUpperCase());   // fork
  const faces = new AbortController();
  onLooks(() => { if (!alive) { faces.abort(); return; } view.querySelectorAll('.ol-face[data-who]').forEach(e => { e.innerHTML = seatFace(e.dataset.who, 'mine' in e.dataset); }); }, faces.signal);
  /** fork: what the host can do with a seat: an AI's place for a friend and back, away with it, a friend to the spectators. */
  function seatTools(s, others) {
    const rm = `<button type="button" class="btn sm ghost" data-seat="${+s.seat}" data-to="remove" title="Remove this seat" aria-label="Remove seat ${+s.seat}" ${others > 1 ? '' : 'disabled'}>${icon('close', 'sm')}</button>`;
    if (s.kind === 'ai') return `<div class="ol-tools"><button type="button" class="btn sm" data-seat="${+s.seat}" data-to="friend" title="Keep this place for a friend">Open for a friend</button></div>${rm}`;
    if (s.kind === 'open') return `<div class="ol-tools"><button type="button" class="btn sm" data-seat="${+s.seat}" data-to="ai" title="An AI plays here">Put an AI here</button></div>${rm}`;
    if (s.kind === 'friend' && s.id) return `<div class="ol-tools"><button type="button" class="btn sm" data-move="${esc(s.id)}" data-watch="1" title="They give up the seat and watch the game">Let them watch</button></div>`;
    return '';
  }
  function seatRow(s, tools = '') {
    const { who, deck } = seatLine(s);
    const badges = [];
    if (s.kind === 'host') badges.push('<span class="chip">Host</span>');
    if (s.kind === 'ai') badges.push('<span class="chip">AI</span>');
    if (s.kind === 'friend') {
      badges.push(s.inGame ? '<span class="chip ol-good">Playing</span>' : s.back != null ? (s.back ? `<span class="chip ol-good">${icon('check', 'sm')} Back</span>` : '<span class="chip ol-wait">Not back yet</span>') : s.ready ? `<span class="chip ol-good">${icon('check', 'sm')} Ready</span>` : '<span class="chip ol-wait">Not ready</span>');
      // R15 live-friends (M4): how long the game has waited for this friend; idle past the limit = a warning
      if (s.inGame && typeof s.deciding === 'number' && s.deciding >= 10) {
        const idle = s.deciding >= (info.idleWarnSeconds || 120);
        badges.push(`<span class="chip ${idle ? 'ol-warn' : 'ol-wait'}" title="${idle ? 'Not answering for a while: you can remove them from the game' : 'The game is waiting for their decision'}">${idle ? icon('warn', 'sm') + ' Idle' : 'Deciding'} ${Math.floor(s.deciding / 60)}:${String(s.deciding % 60).padStart(2, '0')}</span>`);
      }
      // R15 live-friends (M3): a friend on another app version (same protocol, so they can play)
      if (s.app && info.appVersion && s.app !== info.appVersion) badges.push(`<span class="chip ol-warn" title="You have Nenuco ${esc(info.appVersion)}">Nenuco ${esc(s.app)}</span>`);
      // R16 upnp: internet; fork: and how good the connection is
      const via = !s.via ? '' : s.via === 'online' ? 'Online' : s.via === 'internet' ? 'Internet' : 'Home network', g = typeof s.ms !== 'number' || s.inGame ? -1 : s.ms < 150 ? 0 : s.ms < 400 ? 1 : 2;
      if (via || g >= 0) badges.push(`<span class="chip ${['', 'ol-good', '', 'ol-warn'][g + 1]}"${g < 0 ? '' : ` title="A message to them and back takes ${s.ms} ms.${g < 2 ? '' : ' Every action will take a moment: a cable instead of Wi-Fi, or another network, often helps'}"`}>${g < 0 ? via : `${['Good', 'OK', 'Slow'][g]} connection · ${s.ms} ms`}</span>`);
      if (s.connected === false && !s.inGame && s.back == null) badges.push('<span class="chip ol-wait">Away</span>');
      if (s.legality) badges.push(`<span class="chip ol-warn" title="${esc(s.legality)}">${icon('warn', 'sm')} Not format-legal</span>`);
    }
    if (s.banned) badges.push(`<span class="chip ol-warn" title="${esc(s.banned)}">Banned cards (house rules)</span>`);   // 2026-12-17
    return `<div class="ol-row ${s.kind === 'open' ? 'ol-open' : ''} ${s.you ? 'ol-you' : ''}">
      ${s.kind === 'open' ? `<span class="ol-num">${s.seat}</span>` : `<span class="ol-face" aria-hidden="true"${s.kind === 'ai' ? '' : ` data-who="${esc(who)}"${s.you || s.kind === 'host' && tab !== 'join' ? ' data-mine' : ''}`}>${s.kind === 'ai' ? picHtml(picNamed(who)) || 'AI' : seatFace(who, !!s.you || s.kind === 'host' && tab !== 'join')}</span>`}
      <div class="ol-main"><div class="ol-who"><span${s.kind === 'friend' || s.kind === 'host' ? ' translate="no"' : ''}>${esc(who)}</span>${s.you ? ' <span class="dim small">(you)</span>' : ''} ${bracketBadge(s.bracket, tableBr)}</div>
        <div class="dim small">${s.kind === 'open' ? 'Waiting for a friend…' : esc(deck || (s.kind === 'friend' ? 'Choosing a deck…' : ''))}</div></div>
      <div class="ol-badges">${badges.join('')}</div>${tools}
      ${s.id ? `<button type="button" class="btn sm ghost" data-kick="${esc(s.id)}" data-ingame="${s.inGame ? 1 : 0}" aria-label="Remove ${esc(who)}${s.inGame ? ' from the game' : ''}">${icon('close', 'sm')}</button>` : ''}
    </div>`;
  }

  function chatBox(el, onSend) {
    el.innerHTML = `<div class="ol-chat-h small dim">Chat</div><div class="ol-chat-log" aria-live="polite"></div>
      <div class="ol-quick">${QUICK_CHAT.map(q => `<button type="button" class="btn sm" data-q="${esc(q)}">${esc(q)}</button>`).join('')}</div>
      <form class="row ol-chat-form"><input type="text" maxlength="200" placeholder="Say something…" title="Only for one person: /w Name and your message" aria-label="Chat message"><button class="btn sm" type="submit">Send</button></form>`;
    const log = el.querySelector('.ol-chat-log');
    let shown = '';
    el.querySelectorAll('[data-q]').forEach(b => b.onclick = () => onSend(b.dataset.q));
    el.querySelector('form').onsubmit = e => { e.preventDefault(); const i = el.querySelector('input'); if (i.value.trim()) onSend(i.value.trim()); i.value = ''; };
    return {
      set(list) {
        const key = JSON.stringify(list.map(c => c.at));
        if (key === shown) return;
        shown = key;
        log.innerHTML = list.length ? list.map(c => `<div${c.to ? ' class="ol-whisper"' : ''}>${chatLine(c)}</div>`).join('') : '<div class="dim small">No messages yet.</div>';
        log.scrollTop = log.scrollHeight;
      },
    };
  }

  // ------------------------------------------------------------------ join
  function joinSetup(prefill) {
    const r = relay();
    body.innerHTML = `
      <div class="ol-grid">
        <section class="panel" aria-labelledby="h-olj">
          <div class="panel-title"><h2 id="h-olj">Join a friend's room</h2></div>
          <label class="field">Your name<input type="text" id="olJName" maxlength="24" value="${esc(opts.name || '')}" placeholder="Friend" spellcheck="false" autocomplete="nickname"></label>
          <label class="field" style="margin-top:12px">Game code or address
            <input type="text" id="olJCode" value="${esc(prefill || opts.join || '')}" placeholder="K7QM-4TXP-9RBD" spellcheck="false" autocomplete="off" autocapitalize="characters" autocorrect="off"></label>
          <p class="small dim ol-join-hint">Paste your host's game code. An address or a game on your Wi-Fi works too.</p>
          <div class="row" style="margin-top:12px"><button type="button" class="btn primary" id="olJoin">${icon('users', 'sm')} Join</button><button type="button" class="btn" id="olJWatch" title="See the whole game without playing. You never see a hand">${icon('eye', 'sm')} Just watch</button></div>
          <div id="olJoinErr" style="margin-top:12px"></div>
          <details class="ol-lan"><summary class="small">Game code not working? Swap codes by hand</summary><div id="olJCodes"></div></details><!-- fork: connect with codes -->
          <div class="ol-lan" aria-labelledby="h-ollan"><h3 id="h-ollan">Games on your Wi-Fi</h3>
            <div id="olLanList" aria-live="polite"><p class="small dim">Looking for games on your Wi-Fi…</p></div></div>
        </section>
        <section class="panel ol-help" data-m-fold aria-labelledby="h-olhow"><div class="panel-title"><h2 id="h-olhow">How it works</h2></div>
          <ol class="small dim"><li>Your host opens a room and sends you the game code.</li><li>You pick one of your decks; its list goes to the host's Nenuco, which checks it.</li>
          <li>When everyone is ready the host starts. You see only your own hand; Forge on the host's PC or phone runs every rule.</li>
          <li><b>Just watch</b> takes no seat: you see the boards and can ping cards, also when a game is already running.</li></ol></section>
      </div>`;
    guestCodes(body.querySelector('#olJCodes'), invite => {
      const t = guestTarget(invite, '');
      opts.name = body.querySelector('#olJName').value.trim(); saveOpts(opts);
      startGuest(t.url, t.code, opts.name || 'Friend', '');
    });
    const join = watch => {
      const err = body.querySelector('#olJoinErr');
      err.innerHTML = '';
      const game = gameCode(body.querySelector('#olJCode').value);   // fork
      if (game) {
        opts.name = body.querySelector('#olJName').value.trim(); opts.join = body.querySelector('#olJCode').value.trim(); saveOpts(opts);
        joinByCode(game, opts.name || 'Friend', err, body.querySelector('#olJoin'), watch);
        return;
      }
      let t;
      try { t = guestTarget(body.querySelector('#olJCode').value, relay()); } catch (e) { err.innerHTML = `<div class="notice bad">${icon('warn')}<div>${esc(e.message)}</div></div>`; return; }
      opts.name = body.querySelector('#olJName').value.trim(); opts.join = body.querySelector('#olJCode').value.trim(); saveOpts(opts);
      startGuest(t.url, t.code, opts.name || 'Friend', '', watch);
    };
    body.querySelector('#olJoin').onclick = () => join(false);
    body.querySelector('#olJWatch').onclick = () => join(true);   // fork: spectators
    body.querySelector('#olJCode').addEventListener('keydown', e => { if (e.key === 'Enter') body.querySelector('#olJoin').click(); });
    // R30 screens (m15): on a phone, typing the code keeps the Join button in view above the keyboard
    if (onPhone()) {
      const keep = () => { const b = body.querySelector('#olJoin'); if (b && document.activeElement && document.activeElement.id === 'olJCode') b.scrollIntoView({ block: 'nearest' }); };
      const vv = window.visualViewport;
      body.querySelector('#olJCode').addEventListener('focus', () => { setTimeout(keep, 350); setTimeout(keep, 800); });
      if (vv) { vv.addEventListener('resize', keep); const off = () => vv.removeEventListener('resize', keep); window.addEventListener('hashchange', off, { once: true }); }
    }
    scanLan();
  }

  /**
   * R22 p2p: "Games on your Wi-Fi". Rooms open on this network answer LanDiscovery (GET /api/online/discover asks); one
   * tap fills in the invite and joins. Asks every 3 s while this Join form is on screen.
   */
  function scanLan() {
    clearInterval(poll);
    const paintLan = games => {
      const box = body.querySelector('#olLanList');
      if (!box) return false;
      if (!games.length) {
        box.innerHTML = `<p class="small dim">No open games found on this Wi-Fi yet. When a friend opens a room (Host a game, with <b>Home network</b> on), it shows up here.</p>`;
        return true;
      }
      box.innerHTML = `<ul class="ol-lan-list">${games.map(g => {
        const what = [g.format === 'constructed' ? 'Constructed' : 'Commander',
          g.started ? 'playing now' : g.open ? `${g.open} seat${g.open === 1 ? '' : 's'} open` : 'no open seat'].join(' · ');
        const off = !g.compatible ? 'needs the same Nenuco version' : '', seat = g.open && !g.started;
        return `<li><span class="ol-lan-who"><b>${esc(g.name)}</b><span class="small dim">${esc(what)}${off ? ' · ' + esc(off) : ''} · <code>${esc(g.invite)}</code></span></span>
          ${g.watch && !off ? `<button type="button" class="btn sm${seat ? '' : ' primary'}" data-inv="${esc(g.invite)}" data-watch="1">${icon('eye', 'sm')} Watch</button>` : ''}
          ${seat || !g.watch ? `<button type="button" class="btn sm primary" data-inv="${esc(g.invite)}" ${off ? 'disabled' : ''}>${icon('users', 'sm')} Join</button>` : ''}</li>`;
      }).join('')}</ul>`;
      box.querySelectorAll('[data-inv]').forEach(b => b.onclick = () => {
        const code = body.querySelector('#olJCode');
        if (!code) return;
        code.value = b.dataset.inv;
        body.querySelector(b.dataset.watch ? '#olJWatch' : '#olJoin').click();
      });
      return true;
    };
    let busy = false;
    const ask = async () => {
      if (busy || !alive || document.hidden || lobby || tab !== 'join' || !body.querySelector('#olLanList')) return;
      busy = true;
      try { const r = await get('/api/online/discover'); if (alive && !lobby && !paintLan(Array.isArray(r.games) ? r.games : [])) clearInterval(poll); }
      catch (e) { if (e && e.kind === 'missing') { clearInterval(poll); body.querySelector('.ol-lan')?.remove(); } /* else busy: the next try */ }
      finally { busy = false; }
    };
    ask();
    poll = setInterval(ask, 3000);
  }

  // ------------------------------------------------------------------ guest: the lobby
  let gState = guest.state;
  function startGuest(url, code, name, key, watch = false) {
    clearInterval(poll); poll = 0;   // R22 p2p: the Wi-Fi scan of the Join form
    const seatKey = 'online.seat.' + code;   // fork: outlives the window (the address may differ next time, the room code doesn't)
    try { key = key || localStorage.getItem(seatKey) || ''; } catch { /* private mode */ }
    const st = gState = guest.state = { url, code, name, lobby: null, deck: null, deckErr: '', status: 'connecting', statusText: '', chat: [] };
    inRoom.file = inRoom.text = '';
    try { sessionStorage.setItem(SESSION, JSON.stringify({ url, code, name, key, watch })); } catch { /* ignore */ }
    const show = () => { guest.view?.paint(); paintRoomBar(); };   // whichever screen is open now
    lobby = guest.lobby = connectLobby(url, {
      room: code, name, key, watch, app: info.appVersion || '',   // R15 live-friends (M3)
      onStatus: (now, text) => { st.status = now; st.statusText = text || ''; show(); },
      onLobby: m => {
        st.lobby = m; st.chat = m.chat || [];
        readyAgain();
        try { sessionStorage.setItem(SESSION, JSON.stringify({ url, code, name, key: m.key, watch: !!m.watching })); } catch { /* ignore */ }
        try { localStorage.setItem(seatKey, m.key); } catch { /* private mode */ }
        show();
      },
      onDeckOk: m => { st.deck = m; st.deckErr = ''; st.sending = false; show(); toast(`${m.name} is ready to go`, 'good'); },
      onDeckError: t => { st.deckErr = t; st.sending = false; show(); if (!guest.view) toast(t, 'bad', 6000); },
      onChat: m => { st.chat.push(m); if (st.chat.length > 40) st.chat.shift(); show(); if (!guest.view && !gameMounted()) toast(`${m.from}: ${m.text}`); },
      onNotice: t => toast(t),
      onMusic: m => showMusic(m, op => guest.lobby && guest.lobby.music(op)),   // fork: music together
      onMusicError: t => musicTrouble(t),
      onResult: m => { post('/api/records/friend', { you: m.you, deck: inRoom.file ? { file: inRoom.file } : null, result: m.result }).catch(() => {}); },   // fork: views/history.js
      onStart: m => {
        rememberSeat(url, m.token);
        guardStatus();
        if (gameMounted() && !gameDone()) return;   // the lobby reconnected during the game: the table is already up
        toast(m.watch ? "You're watching the game" : `The game is starting: you're seat ${m.seat}`, 'good');
        mountGame(url);
      },
      onGone: (text, why, m) => {
        guest.lobby = guest.state = null; guest.again = false;
        endMusic();   // fork
        post('/api/online/meet/leave', {}).catch(() => {});   // fork: stop reconnecting
        try { sessionStorage.removeItem(SESSION); } catch { /* ignore */ }
        paintRoomBar();
        if (guest.view) guest.view.gone(text, why, m && m.canWatch ? () => startGuest(url, code, name, '', true) : null); else if (!gameMounted()) toast(text, why === 'closed' ? '' : 'bad', 8000);
      },
    });
    guestLobbyView();
  }
  /** fork: "Play another" on the result screen: the same deck, ready. */
  function readyAgain() {
    const m = guest.state && guest.state.lobby, me = m && m.seats.find(s => s.you);
    if (!guest.again || !me || m.started) return;
    guest.again = false;
    if (me.deck && !me.ready && !m.resumeTurn) guest.lobby.ready(true);
  }
  // the room's news for this screen; between two visits nobody draws them
  const ownView = {
    paint() { if (!alive || tab !== 'join') return; if (body.querySelector('#olGList')) paintGuest(); else guestLobbyView(); },   // keep the deck choice and a half-typed message
    gone(text, why, watch) {
      lobby = null; gState = null;
      if (!alive) return;
      tab = 'join';
      renderTab();
      const err = body.querySelector('#olJoinErr');
      if (err) err.innerHTML = `<div class="notice ${why === 'closed' ? '' : 'bad'}">${icon('warn')}<div>${esc(text)}${watch ? `<div style="margin-top:8px"><button type="button" class="btn sm primary" data-watch-now>${icon('eye', 'sm')} Watch the game</button></div>` : ''}</div></div>`;
      if (err && watch) err.querySelector('[data-watch-now]').onclick = watch;   // fork: no seat for them, but room to watch
    },
  };
  /** Sends a deck to the host. quiet = it was changed since it was sent: nothing to say when it can't be read. */
  async function sendDeck(v, quiet) {
    const spec = specOf(v), st = guest.state;
    if (!spec || !st) return;
    try {
      if (spec.precon) { inRoom.file = ''; lobby.deck({ precon: spec.precon }); }
      else {
        const f = await api.deckFile(spec.file);
        if (!f || f.error || !f.text) throw new Error((f && f.error) || 'Could not read that deck.');
        if (quiet && f.text === inRoom.text) return;
        if (!guest.lobby || guest.state !== st) return;
        inRoom.file = spec.file; inRoom.text = f.text;
        if (quiet) toast(`${deckTitle(spec.file)} was changed: the room gets the new list.`);
        guest.lobby.deck({ name: deckTitle(spec.file), text: f.text, commanders: f.commanders || [] });
      }
      st.sending = true; st.deckErr = '';
    } catch (e) { if (quiet) return; st.sending = false; st.deckErr = e.message; }
    paintGuest();
  }
  /** "Edit": the deck opens in the Deck Lab; the room stays, and its bar there leads back. */
  async function editDeck(v) {
    const spec = specOf(v);
    if (!spec) { toast('Choose a deck first.'); return false; }
    const { openInLab } = await import('./home.js');
    await openInLab(spec);
    return !/^#\/?online/.test(location.hash);
  }

  function guestLobbyView() {
    if (!gState) { joinSetup(); return; }
    body.innerHTML = `
      <div class="ol-grid">
        <section class="panel" aria-labelledby="h-olg">
          <div class="panel-title"><h2 id="h-olg">Room <span class="ol-code sm">${esc(gState.code)}</span></h2><span class="small dim" id="olGStatus"></span></div>
          <div class="ol-list" id="olGList"><div class="row dim"><span class="spinner"></span> Connecting to the room…</div></div>
          <p class="small ol-watchers" id="olGWatchers"></p><!-- fork -->
          <div class="divider"></div>
          <div id="olGChat"></div>
          <details class="ol-lan" id="olGCodes" hidden><summary class="small">Lost the connection? Swap new codes</summary><div></div></details>
        </section>
        <section class="panel ol-gwatch" id="olGWatch" aria-labelledby="h-olgw" hidden><!-- fork: a spectator's side -->
          <div class="panel-title"><h2 id="h-olgw">${icon('eye', 'sm')} You're watching</h2></div>
          <p class="small dim">The table opens by itself when the game starts. You see the boards, the stack and the log, never a hand, and you can ping cards for everyone.</p>
          <div class="row ol-g-row"><button type="button" class="btn primary" id="olGWBack" hidden>${icon('eye', 'sm')} Watch the game</button><button type="button" class="btn" id="olGSit">${icon('users', 'sm')} Take a seat</button>
            <span class="spacer"></span><button type="button" class="btn danger" id="olGWLeave">Leave</button></div>
          <p class="small dim" id="olGSitNote"></p>
        </section>
        <section class="panel" id="olGPlay" aria-labelledby="h-olgd">
          <div class="panel-title"><h2 id="h-olgd"><span class="step-num">1</span>Your deck</h2><span class="chip" id="olGFmt"></span></div>
          <div id="olGResume"></div><!-- fork: a saved game: nothing to choose -->
          <div id="olGTable"></div><!-- fork: the table's bracket --><p class="small dim" id="olGClock"></p>
          <label class="field">Deck<select id="olGDeck">${deckOptions(opts.guestDeck || '')}</select></label>${bracketBox}${deckRetryNote()}
          <div class="row" style="margin-top:10px"><button type="button" class="btn" id="olGSend">${icon('check', 'sm')} Use this deck</button><button type="button" class="btn ghost" id="olGEdit" title="Opens it in the Deck Lab. You keep your seat.">${icon('lab', 'sm')} Edit this deck</button></div>
          <div id="olGDeckNote" style="margin-top:12px"></div>
          <div class="divider"></div>
          <div id="olGHouse"></div><!-- 2026-12-17: the host's house rules, seen before ready -->
          <div class="panel-title"><h2><span class="step-num">2</span>Ready?</h2></div>
          <div class="row ol-g-row"><button type="button" class="btn primary" id="olGReady">I'm ready</button><button type="button" class="btn" id="olGBack" hidden>${icon('swords', 'sm')} Back to the game</button>
            <span class="spacer"></span><button type="button" class="btn" id="olGToWatch" title="Gives up your seat; you see the boards, never a hand" hidden>${icon('eye', 'sm')} Just watch</button><button type="button" class="btn danger" id="olGLeave">Leave</button></div>
          <p class="small dim" style="margin-top:12px">Your deck list is sent to the host's Nenuco when you press <b>Use this deck</b>. Your look and your proxies go along; nothing else from your ${onAndroid() ? 'phone' : DEV} is shared.</p>
        </section>
      </div>`;
    if (gState.url.startsWith('ws://127.0.0.1:')) {
      const codes = body.querySelector('#olGCodes');
      codes.hidden = false;
      guestCodes(codes.querySelector('div'), () => toast('Connected again'));
    }
    gState.paintDecks = bracketPicker(body.querySelector('#olGDeck'), () => ({ commander: gState?.lobby?.format !== 'constructed', table: gState?.lobby?.bracket || 0 }));   // fork
    gState.chatBox = chatBox(body.querySelector('#olGChat'), text => lobby && lobby.chat(text));
    body.querySelector('#olGSend').onclick = async () => {
      const v = body.querySelector('#olGDeck').value;
      const spec = specOf(v);
      if (!spec) { gState.deckErr = 'Choose a deck first.'; paintGuest(); return; }
      opts.guestDeck = v; saveOpts(opts);
      gState.sending = true; gState.deckErr = ''; paintGuest();
      sendDeck(v);
    };
    body.querySelector('#olGEdit').onclick = async () => {
      if (!(await editDeck(body.querySelector('#olGDeck').value))) return;
      const me = guest.state?.lobby?.seats.find(s => s.you);
      if (me && me.ready && guest.lobby) { guest.lobby.ready(false); toast("You're not ready while you change your deck. Say so again when you are back."); }
    };
    body.querySelector('#olGReady').onclick = () => {
      const me = gState.lobby && gState.lobby.seats.find(s => s.you);
      if (lobby) lobby.ready(!(me && me.ready));
    };
    body.querySelector('#olGBack').onclick = body.querySelector('#olGWBack').onclick = () => mountGame(gState.url);
    body.querySelector('#olGToWatch').onclick = () => lobby && lobby.watch(true);   // fork: spectators
    body.querySelector('#olGSit').onclick = () => lobby && lobby.watch(false);
    body.querySelector('#olGLeave').onclick = body.querySelector('#olGWLeave').onclick = async () => {
      const seated = !gState.lobby?.watching;
      if (seated && !(await confirmDialog('Leave the room?', 'Your seat goes to someone else (or an AI).', 'Leave', 'danger'))) return;
      if (lobby) lobby.leave();
      post('/api/online/meet/leave', {}).catch(() => {});   // fork
      lobby = null; gState = null;
      guest.lobby = guest.state = null;
      endMusic();   // fork
      try { sessionStorage.removeItem(SESSION); } catch { /* ignore */ }
      renderTab();
    };
    paintGuest();
  }

  function paintGuest() {
    if (!alive || !gState || tab !== 'join' || !body.querySelector('#olGList')) return;
    const L = gState.lobby;
    const st = body.querySelector('#olGStatus');
    st.textContent = gState.status === 'open' ? (L ? `Host: ${L.host}` : '') : gState.status === 'reconnecting' ? (gState.statusText || 'Reconnecting…') : 'Connecting…';
    if (L) {
      tableBr = L.format === 'constructed' ? 0 : Number(L.bracket) || 0;   // fork
      const says = L.format === 'constructed' || L.bracket == null ? '' : tableBr ? `<b>This table is Bracket ${tableBr}</b> · ${(BRACKETS.find(b => b[0] === tableBr) || [])[1] || ''}` : 'This table takes any bracket.';
      const re = body.querySelector('#olGResume'), t = L.resumeTurn && !L.started ? `<p class="ol-table-says on"><b>This room continues your game from turn ${+L.resumeTurn}.</b><br>It opens as soon as the host continues it.</p>` : '';
      if (re.innerHTML !== t) re.innerHTML = t;
      re.closest('.panel').classList.toggle('ol-resuming', !!t);
      const at = body.querySelector('#olGTable');
      if (at.dataset.says !== says) { at.dataset.says = says; at.innerHTML = says ? `<p class="ol-table-says${tableBr ? ' on' : ''}">${says}</p>` : ''; }
      body.querySelector('#olGClock').textContent = L.clock ? `Turn clock: ${L.clock} min. It shows how long each turn takes and never ends one.` : '';
      gState.paintDecks?.();
      body.querySelector('#olGList').innerHTML = L.seats.map(s => seatRow(L.resumeTurn && s.kind === 'friend' ? { ...s, back: !!s.connected } : s)).join('');
      body.querySelector('#olGFmt').textContent = L.format === 'constructed' ? 'Constructed' : 'Commander';
      {   // fork: spectators
        const w = body.querySelector('#olGWatchers'), line = watchersLine(L.watchers), sit = body.querySelector('#olGSit');
        if (w.dataset.html !== line) { w.dataset.html = line; w.innerHTML = line; }
        body.querySelector('#olGWatch').hidden = !L.watching;
        body.querySelector('#olGPlay').hidden = !!L.watching;
        body.querySelector('#olGWBack').hidden = !L.playing;
        body.querySelector('#olGToWatch').hidden = !L.watchers || !!L.resumeTurn || !!L.started;
        sit.hidden = !!L.resumeTurn;
        sit.disabled = !L.canSit;
        body.querySelector('#olGSitNote').textContent = L.resumeTurn || L.canSit ? '' : L.playing ? 'You can take a seat when this game is over.' : 'Every seat is taken by a player. The host can add one.';
      }
      const me = L.seats.find(s => s.you) || {};
      const ready = body.querySelector('#olGReady');
      ready.textContent = me.ready ? 'Not ready' : "I'm ready";
      ready.className = me.ready ? 'btn' : 'btn primary';
      ready.disabled = !me.deck || !!me.inGame;
      body.querySelector('#olGBack').hidden = !(L.started || me.inGame);
      body.querySelector('#olGHouse').innerHTML = L.houseRules   // 2026-12-17
        ? `<div class="notice warn" role="note">${icon('warn')}<div><b>House rules: banned cards allowed.</b> The host allows cards from the banned list in everyone's own deck for this game. Ready up only if that is fine with you.</div></div>` : '';
    }
    const note = body.querySelector('#olGDeckNote');
    note.innerHTML = gState.sending ? '<div class="row dim"><span class="spinner"></span> The host is checking your deck…</div>'
      : gState.deckErr ? `<div class="notice bad">${icon('warn')}<div>${esc(gState.deckErr)}</div></div>`
      : gState.deck ? `<div class="notice good">${icon('check')}<div><b>${esc(gState.deck.name)}</b>${gState.deck.commander ? ` · ${esc(gState.deck.commander)}` : ''} · ${gState.deck.cards} cards${gState.deck.legality ? `<br><span class="small">Not format-legal: ${esc(gState.deck.legality)}. The host allows it.</span>` : ''}${gState.deck.banned ? `<br><span class="small">${esc(gState.deck.banned)}</span>` : ''}</div></div>` : '';
    if (gState.chatBox) gState.chatBox.set(gState.chat || []);
  }

  /**
   * The table asks this computer's own server whether "its" game still exists after a few failed reconnects, and shows
   * "This game has ended" when not. A friend's game runs on the host, so while the room is open that question is not
   * asked here (the host's socket says "ended" itself). See the note for table.js in docs/MULTIPLAYER.md.
   */
  function guardStatus() {
    if (restoreFetch) return;
    const orig = window.fetch;
    window.fetch = function (input, init) {
      const u = typeof input === 'string' ? input : input && input.url;
      if (gameMounted() && typeof u === 'string' && /(^|\/\/[^/]+)\/api\/game\/status/.test(u) && !/^https?:\/\/(?!127\.0\.0\.1|localhost)/.test(u)) {
        return Promise.resolve(new Response('{}', { status: 503, headers: { 'Content-Type': 'application/json' } }));
      }
      return orig.call(this, input, init);
    };
    restoreFetch = () => { window.fetch = orig; restoreFetch = null; };
  }

  if (lobby) tab = 'join';   // fork: still in the room
  guest.view = ownView;
  renderTab();
  if (lobby) {
    readyAgain();
    if (inRoom.file && gState.lobby && !gState.lobby.started) sendDeck('file:' + inRoom.file, true);   // edited meanwhile
  }
  // a reload while in a friend's room: back into it (and to the table, if the game is on)
  if (!lobby && saved && saved.url && !info.hosting) startGuest(saved.url, saved.code, saved.name || opts.name || 'Friend', saved.key || '', !!saved.watch);

  return () => {
    if (endFriends) { endFriends(); endFriends = null; }   // fork
    alive = false;
    stopShort();
    clearInterval(poll);
    // leaving this screen keeps the room: a hosted one is on the server, a friend's connection is in common/room.js
    if (guest.view === ownView) guest.view = null;
    if (restoreFetch && !gameMounted()) restoreFetch();
  };
}
