// Nenuco: Play with friends > Friends (the friends list, invites, open tables) and the same in the host's room.
// The list lives on this computer (Friends.java); a small meeting point (tools/meeting-cloudflare) says who is there and passes
// invites on. An invite brings the game code; the game goes through the meeting point too, encrypted between the players (Tunnel.java). GPL-3.0-or-later; see NOTICE.md.
import { get, post } from '../common/api.js';
import { esc, icon, toast, confirmDialog } from '../common/ui.js';

const showCode = c => String(c || '').replace(/(.{4})(?=.)/g, '$1-');
const call = (what, req = {}) => post('/api/online/friends/' + what, req);
const kind = t => t.format === 'constructed' ? 'Constructed' : t.bracket ? `Bracket ${+t.bracket}` : 'Commander';
const seats = n => `${+n} seat${+n === 1 ? '' : 's'} free`;
const STATE = { online: 'Online', game: 'In a game', offline: 'Offline' };
const KNOCK = { waiting: 'Waiting for the host to answer…', no: 'The host said no.', full: 'The table is full now.', gone: 'The table is gone.', slow: 'Too many requests. Wait a minute.', late: 'The host did not answer.' };
const CONNECTING = { connecting: 'Connecting to the friends list…', error: 'The friends list can’t be reached right now. It tries again by itself. Game codes still work.', off: 'The friends list is off.' };
const deckSays = d => !d ? '' : [d.bracket ? `Bracket ${+d.bracket}` : '', (d.commander || []).join(' & ')].filter(Boolean).join(' · ');

/** Draws only what changed, so a click or a selection is never lost to the next look at the server. */
function put(el, html) { if (el && el.dataset.html !== html) { el.dataset.html = html; el.innerHTML = html; } }
const dot = s => `<span class="fr-dot ${esc(s)}" aria-hidden="true"></span>`;

/** A loop that asks the server every two seconds while el is on the page. act(what, req) = one action, then a repaint. */
function live(el, paint, alive) {
  let timer = 0, last = null;
  const show = v => { if (v && el.isConnected && alive()) { last = v; paint(v); } };
  const look = async () => {
    clearTimeout(timer);
    if (!el.isConnected || !alive()) return;
    try { if (!document.hidden) show(await get('/api/online/friends')); } catch { /* the next look */ }
    timer = setTimeout(look, 2000);
  };
  const act = async (what, req) => {
    try {
      const v = await call(what, req);
      show(v);
      if (v && v.ok === false) { toast(v.error, 'bad'); return null; }
      return v;
    } catch (e) { toast(e.message, 'bad'); return null; }
  };
  return { look, act, now: () => last, stop: () => clearTimeout(timer) };
}

/**
 * The tab. o: {body, name, setName(n), deckOptions, specOf, deck, setDeck(v), join(code, err, button) (connects by game code), alive(), take (id of an invite to accept now)}
 * Returns a function that ends it.
 */
export function friendsPage(o) {
  const { body } = o;
  body.innerHTML = `<div class="ol-grid" id="frMain">
      <section class="panel" aria-labelledby="h-frl">
        <div class="panel-title"><h2 id="h-frl">Your friends</h2><span class="dim small" id="frState" aria-live="polite"></span></div>
        <div id="frJoinErr" aria-live="polite"></div>
        <div id="frInvites"></div><div id="frAsks"></div>
        <div class="ol-list" id="frList"></div>
        <div class="divider"></div>
        <form id="frAdd"><label class="field">Add a friend
          <input type="text" id="frCode" maxlength="20" placeholder="Their friend code" spellcheck="false" autocomplete="off" autocapitalize="characters"></label>
          <div class="row" style="margin-top:8px"><button class="btn sm primary" type="submit">${icon('plus', 'sm')} Send request</button></div></form>
        <div id="frWants"></div>
        <div class="fr-mine"><label class="field">Your name<input type="text" id="frName" maxlength="24" value="${esc(o.name)}" placeholder="Player" spellcheck="false" autocomplete="nickname"></label>
          <div><div class="small dim">Your friend code</div><div class="ol-copy"><code id="frMyCode" translate="no">…</code><button type="button" class="btn sm" id="frCopy">Copy</button></div></div></div>
        <p class="small dim">Send your friend code once to people you know. After that you see each other here and can invite with one press. It is not a game code.</p>
        <div id="frBlocked"></div>
      </section>
      <section class="panel" aria-labelledby="h-frt">
        <div class="panel-title"><h2 id="h-frt">Open tables</h2></div>
        <p class="small dim">Tables of people who let anyone ask. The host decides who comes in.</p>
        <label class="field">The deck you bring<select id="frDeck">${o.deckOptions(o.deck)}</select></label>
        <div id="frKnock" aria-live="polite"></div>
        <div class="ol-list" id="frTables" style="margin-top:12px"></div>
        <p class="small dim" style="margin-top:14px">To open your own table to anyone, open a room under <b>Host a game</b> and switch on <b>Anyone may ask to join</b>.</p>
        <p class="small dim cp-all">${icon('info', 'sm')} The host sees your name, your deck's bracket and its commander. The game goes through the meeting point, so nobody learns your internet address.</p>
      </section></div>`;
  const $ = s => body.querySelector(s), err = $('#frJoinErr');
  let joining = false;

  async function take(i, button) {
    if (joining) return;
    joining = true;
    try { await L.act('answer', { id: i.id, ok: true }); await o.join(i.code, err, button || {}); } finally { joining = false; }
  }

  function paint(v) {
    put($('#frState'), v.status === 'ready' ? `${v.friends.filter(f => f.state !== 'offline').length} online` : `${v.status === 'connecting' ? '<span class="spinner"></span> ' : ''}${esc(CONNECTING[v.status] || v.note || CONNECTING.connecting)}`);
    if (v.code) $('#frMyCode').textContent = showCode(v.code);
    put($('#frInvites'), v.invites.map(i => `<div class="notice good fr-call"><div><b translate="no">${esc(i.name)}</b> <span>invites you to a game</span><div class="small dim"><span>${esc(kind(i))}</span> · ${seats(i.free)}</div></div>
      <button type="button" class="btn sm primary" data-take="${esc(i.id)}">Join</button><button type="button" class="btn sm ghost" data-do="answer" data-id="${esc(i.id)}">No thanks</button></div>`).join(''));
    put($('#frAsks'), v.asks.map(a => `<div class="notice fr-call"><div><b translate="no">${esc(a.name)}</b> <span>wants to be your friend</span></div>
      <button type="button" class="btn sm primary" data-do="accept" data-id="${esc(a.id)}">Accept</button><button type="button" class="btn sm" data-do="refuse" data-id="${esc(a.id)}">No</button>
      <button type="button" class="btn sm ghost" data-block="${esc(a.id)}" data-name="${esc(a.name)}">Block</button></div>`).join(''));
    put($('#frList'), v.friends.length ? v.friends.map(f => `<div class="ol-row">${dot(f.state)}<div class="ol-main"><div class="ol-who" translate="no">${esc(f.name)}</div><div class="dim small">${STATE[f.state] || 'Offline'}</div></div>
      <button type="button" class="btn sm ghost" data-remove="${esc(f.id)}" data-name="${esc(f.name)}">Remove</button><button type="button" class="btn sm ghost" data-block="${esc(f.id)}" data-name="${esc(f.name)}">Block</button></div>`).join('')
      : '<p class="small dim">Nobody here yet. Swap friend codes with somebody.</p>');
    put($('#frWants'), v.wants.map(w => `<div class="ol-row fr-want"><div class="ol-main"><div class="ol-who" translate="no">${esc(w.name || showCode(w.code))}</div><div class="dim small">Request sent. They see it when their app is open.</div></div>
      <button type="button" class="btn sm ghost" data-forget="${esc(w.code)}">Take back</button></div>`).join(''));
    put($('#frBlocked'), !v.blocked.length ? '' : `<details class="ol-more"><summary class="small">Blocked people (<span>${v.blocked.length}</span>)</summary>${v.blocked.map(b =>
      `<div class="ol-row"><div class="ol-main"><div class="ol-who" translate="no">${esc(b.name)}</div></div><button type="button" class="btn sm ghost" data-unblock="${esc(b.code)}">Unblock</button></div>`).join('')}</details>`);
    const k = v.knock, waiting = k && k.state === 'waiting';
    put($('#frKnock'), !k || k.state === 'in' ? '' : `<div class="notice fr-call" style="margin-top:12px"><div><b translate="no">${esc(k.name || '')}</b><div class="small">${waiting ? '<span class="spinner"></span> ' : ''}${esc(KNOCK[k.state] || KNOCK.gone)}</div></div>
      <button type="button" class="btn sm ghost" data-do="unknock">${waiting ? 'Take back' : 'OK'}</button></div>`);
    put($('#frTables'), v.status !== 'ready' ? '' : !v.looked ? '<p class="small dim"><span class="spinner"></span> Looking for open tables…</p>' : !v.tables.length ? '<p class="small dim">No open tables right now.</p>'
      : v.tables.map(t => `<div class="ol-row"><div class="ol-main"><div class="ol-who" translate="no">${esc(t.name)}</div><div class="dim small"><span>${esc(kind(t))}</span> · ${+t.people} players · ${seats(t.free)}</div></div>
        <button type="button" class="btn sm" data-knock="${esc(String(t.id))}" ${waiting ? 'disabled' : ''}>Ask to join</button></div>`).join(''));
    if (k && k.state === 'in' && k.code && !joining) {   // the host said yes: straight in
      joining = true;
      Promise.resolve(o.join(k.code, err, {}, true)).finally(() => { call('unknock').catch(() => {}).finally(() => { joining = false; }); });
    }
    if (o.take) { const i = v.invites.find(x => x.id === o.take); o.take = ''; if (i) take(i); else toast('That invite is over.'); }
  }
  const L = live(body.querySelector('#frMain'), paint, o.alive);

  body.querySelector('#frMain').addEventListener('click', async e => {
    const b = e.target.closest('button'), d = b && b.dataset;
    if (!d) return;
    if (d.take) { const i = (L.now()?.invites || []).find(x => x.id === d.take); if (i) take(i, b); }
    else if (d.do) L.act(d.do, { id: d.id || '', ok: false });
    else if (d.forget) L.act('forget', { code: d.forget });
    else if (d.unblock) L.act('unblock', { code: d.unblock });
    else if (d.knock) L.act('knock', { table: d.knock, deck: o.specOf($('#frDeck').value) || undefined });
    else if (d.remove) { if (await confirmDialog(`Remove ${d.name}?`, 'You no longer see each other. Either of you can ask again.', 'Remove', 'danger')) L.act('remove', { id: d.remove }); }
    else if (d.block) { if (await confirmDialog(`Block ${d.name}?`, 'They can’t ask you, invite you or see your open tables. They are not told.', 'Block', 'danger')) L.act('block', { id: d.block }); }
  });
  $('#frAdd').onsubmit = async e => { e.preventDefault(); const i = $('#frCode'); if (i.value.trim() && await L.act('add', { code: i.value })) { i.value = ''; toast('Request sent', 'good'); } };
  $('#frCopy').onclick = () => { const c = L.now()?.code; if (c) navigator.clipboard.writeText(showCode(c)).then(() => toast('Copied'), () => toast('Select it and press Ctrl+C', 'bad')); };
  $('#frName').onchange = e => { o.setName(e.target.value.trim()); L.act('open', { name: e.target.value.trim() }); };
  $('#frDeck').onchange = e => { o.setDeck(e.target.value); if (L.now()?.knock?.state === 'waiting') L.act('deck', { deck: o.specOf(e.target.value) || undefined }); };
  // (the open tables are only asked for while this page is up)
  L.act('open', { name: o.name, here: true }).then(() => L.act('look', { on: true })).finally(L.look);
  return () => { L.stop(); call('look', { on: false }).catch(() => {}); };
}

/** The host's room: invite friends, "Anyone may ask to join", who asks. Returns set(room view), called with every look at the room. */
export function hostFriends(el, name, alive) {
  el.innerHTML = `<div class="divider"></div><div class="ol-watch-h"><b>Invite friends</b> <span class="dim small" data-st></span></div><div class="ol-list" data-list></div>
    <label class="ol-check" style="margin-top:12px"><input type="checkbox" data-open><span><b>Anyone may ask to join</b></span></label>
    <p class="small dim cp-all" style="margin:2px 0 0">Your table is on the list of open tables and you decide who comes in. The game goes through the meeting point, so nobody learns your internet address.</p>
    <div class="small dim" data-says aria-live="polite"></div><div data-knocks aria-live="polite"></div>`;
  const q = s => el.querySelector(s), box = q('[data-open]');
  let busy = false;
  const L = live(el, v => {
    put(q('[data-st]'), v.status === 'ready' ? '' : esc(CONNECTING[v.status] || CONNECTING.connecting));
    const there = v.friends.filter(f => f.state !== 'offline');
    put(q('[data-list]'), there.length ? there.map(f => `<div class="ol-row">${dot(f.state)}<div class="ol-main"><div class="ol-who" translate="no">${esc(f.name)}</div><div class="dim small">${f.invited === 'no' ? 'Said no thanks' : STATE[f.state]}</div></div>
      ${f.invited && f.invited !== 'no' && f.invited !== 'away' ? `<span class="chip ol-wait">Invited</span><button type="button" class="btn sm ghost" data-un="${esc(f.id)}">Take back</button>` : `<button type="button" class="btn sm" data-inv="${esc(f.id)}">Invite</button>`}</div>`).join('')
      : `<p class="small dim">${v.friends.length ? 'None of your friends is online now.' : 'Add friends under <b>Friends</b>, then you can invite them here with one press.'}</p>`);
    put(q('[data-says]'), !box.checked || !v.tableSays ? '' : v.tableSays === 'listed' ? 'Your table is on the list.' : esc(v.tableSays));
    put(q('[data-knocks]'), v.knocks.map(k => `<div class="notice good fr-call"><div><b translate="no">${esc(k.name)}</b> <span>asks to join your table</span><div class="small dim" translate="no">${esc(deckSays(k.deck))}</div></div>
      <button type="button" class="btn sm primary" data-let="${esc(k.id)}">Let them in</button><button type="button" class="btn sm" data-no="${esc(k.id)}">No</button><button type="button" class="btn sm ghost" data-bl="${esc(k.id)}">Block</button></div>`).join(''));
  }, alive);
  el.onclick = e => {
    const d = e.target.closest('button')?.dataset;
    if (!d) return;
    if (d.inv) L.act('invite', { id: d.inv }); else if (d.un) L.act('uninvite', { id: d.un });
    else if (d.let) L.act('let', { id: d.let, ok: true }); else if (d.no) L.act('let', { id: d.no, ok: false }); else if (d.bl) L.act('block', { id: d.bl });
  };
  box.onchange = async () => { busy = true; if (!await L.act('table', { on: box.checked })) box.checked = !box.checked; busy = false; };
  L.act('open', { name, here: true }).finally(L.look);
  return room => { if (!busy) box.checked = !!room.anyone; el.hidden = !!room.started || !!room.resume; };
}
