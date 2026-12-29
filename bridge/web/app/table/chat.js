// Proliferate fork: talking to your friends during a match. The Chat button (or C) opens a small window with what was said, a
// line to type in and a few ready answers. While it is closed, a new message shows up at the table with its writer's name and
// the button counts what you haven't read. The host's app passes everything on (OnlineHost.write). The AIs talk here too, and make
// deals (TableTalk.java): "To" picks who reads a message, a whisper ("/w Name ...") is for that one only. GPL-3.0-or-later; see NOTICE.md.
import { esc } from './util.js';
import { QUICK_CHAT, DEAL_TRUCE, dealTarget, chatLine } from '../common/lobby.js';

const MAX = 40, SHOW_MS = 8000;

/** o: {root, button, send, online(), tell(text), me() -> your name, players() -> [{name, out}] of the others, sound(), still(), signal} */
export function createChat(o) {
  const { root, button, signal } = o;
  const box = document.createElement('section');
  box.className = 'tw-chat';
  box.hidden = true;
  box.setAttribute('aria-label', 'Chat with the table');
  box.innerHTML = `<header><b>Chat</b><button type="button" class="tw-x" aria-label="Close the chat">×</button></header>
    <div class="tw-chat-deals" hidden></div>
    <div class="tw-chat-log" role="log" aria-live="polite"></div>
    <div class="tw-chat-quick"></div>
    <form><select aria-label="Who reads it" title="Who reads it"></select><input type="text" maxlength="200" placeholder="Write to everyone…" aria-label="Message to everyone at the table" autocomplete="off"><button type="submit" class="tw-btn">Send</button></form>`;
  const pops = document.createElement('div');
  pops.className = 'tw-chat-pops';
  pops.setAttribute('aria-live', 'polite');
  root.append(box, pops);   // over the question windows too: they can stay open for a while
  const log = box.querySelector('.tw-chat-log'), input = box.querySelector('input'), toBox = box.querySelector('select'), quick = box.querySelector('.tw-chat-quick'), dealBox = box.querySelector('.tw-chat-deals');
  const badge = button.querySelector('.tw-chat-n');
  let list = [], unread = 0, ais = [], deals = [], to = '';   // to: a name = only they read it, '' = everybody
  const wrote = [];   // what I just wrote: at the table my name may be another one than in the room ("Gus 2")
  /** Just above the hand, whatever its height is. */
  const place = () => {
    const mid = root.querySelector('.tw-mid'), R = root.getBoundingClientRect(), up = mid ? Math.max(8, R.bottom - mid.getBoundingClientRect().bottom + 8) : 216;
    // the music box floats over the table where the player left it: beside it, not under it
    const m = document.querySelector('.mb')?.getBoundingClientRect(), top = R.bottom - up - 360, beside = m && m.left - R.left < 200 && m.bottom > top && m.top < R.bottom - up && m.right - R.left + 340 < R.width;
    for (const e of [box, pops]) { e.style.bottom = up + 'px'; e.style.left = beside ? m.right - R.left + 8 + 'px' : ''; }
  };

  const line = m => `<p class="${m.mine ? 'tw-chat-me' : ''}${m.to ? ' tw-chat-wh' : ''}">${chatLine(m)}</p>`;
  /** Who can be spoken to, what can be asked of them, and the deals there are. */
  function people() {
    const all = o.players(), here = all.filter(p => !p.out);
    if (to && !here.some(p => p.name === to)) to = '';
    const opts = `<option value="">Everyone</option>${here.map(p => `<option value="${esc(p.name)}" translate="no">${esc(p.name)}</option>`).join('')}`;
    if (toBox.dataset.o !== opts) { toBox.dataset.o = opts; toBox.innerHTML = opts; }
    toBox.value = to;
    input.placeholder = to ? 'Only they read this…' : 'Write to everyone…';
    const talkers = here.filter(p => ais.includes(p.name)), friends = all.some(p => !ais.includes(p.name));
    const ask = talkers.length && here.length > 1 && (!to || ais.includes(to));
    const html = (ask ? `<button type="button" class="tw-deal" data-q="${DEAL_TRUCE}">${DEAL_TRUCE}</button>${here.filter(p => p.name !== to).map(p => `<button type="button" class="tw-deal" data-q="${esc(dealTarget(p.name))}" title="Ask for help against ${esc(p.name)}">Against ${esc(p.name)}</button>`).join('')}` : '')
      + QUICK_CHAT.filter((q, i) => friends || i === 0 || i === 3 || i === 4).map(q => `<button type="button" data-q="${esc(q)}">${esc(q)}</button>`).join('');
    if (quick.dataset.o !== html) { quick.dataset.o = html; quick.innerHTML = html; }
    dealBox.hidden = !deals.length;
    dealBox.innerHTML = deals.map(d => `<span>${d.kind === 'truce' ? `Truce with ${esc(d.with)} until turn ${d.until}` : `${esc(d.with)} goes after ${esc(d.about)} until turn ${d.until}`}</span>`).join('');
  }
  function paint() {
    log.innerHTML = list.length ? list.map(line).join('') : `<p class="tw-dim">${ais.length ? 'No messages yet. The AIs answer, and keep their deals: ask one for a truce, or for help against somebody.' : 'No messages yet. Everyone at the table can read what you write.'}</p>`;
    log.scrollTop = log.scrollHeight;
    badge.hidden = !unread;
    badge.textContent = unread > 9 ? '9+' : unread;
  }
  function open(on) {
    box.hidden = !on;
    button.classList.toggle('tw-on', on);
    button.setAttribute('aria-expanded', String(on));
    if (!on) { button.blur(); return; }
    unread = 0;
    place();
    pops.replaceChildren();
    people();
    paint();
    input.focus({ preventScroll: true });
  }
  /** One new message. */
  function show(m) {
    if (!m || !m.text || list.some(x => x.at === m.at && x.from === m.from && x.text === m.text)) return;
    const i = wrote.indexOf(m.text), mine = m.mine || !m.ai && (m.from === o.me() || i >= 0);
    if (i >= 0) wrote.splice(i, 1);
    list.push({ ...m, mine });
    if (list.length > MAX) list.shift();
    if (box.hidden && !mine) {
      unread++;
      place();
      const p = document.createElement('button');
      p.type = 'button';
      p.className = 'tw-chat-pop' + (o.still() ? ' tw-still' : '');
      p.title = 'Open the chat';
      p.innerHTML = chatLine(m);
      p.classList.toggle('tw-chat-wh', !!m.to);
      p.onclick = () => { if (m.to) to = m.from; open(true); };   // a whisper is answered with a whisper
      pops.append(p);
      while (pops.children.length > 3) pops.firstChild.remove();
      setTimeout(() => p.remove(), SHOW_MS);
    }
    if (!mine && (!m.ai || m.to)) o.sound();   // what an AI says to everybody is only read
    paint();
  }
  /** What was said before this table opened (the room, a reload): nothing to announce. */
  function history(all) {
    list = (Array.isArray(all) ? all : []).filter(m => m && m.text).slice(-MAX).map(m => ({ ...m, mine: m.mine || !m.ai && m.from === o.me() || list.some(x => x.mine && x.at === m.at) }));
    paint();
  }
  /** False when it could not be sent (what was typed stays). */
  function say(text) {
    const t = String(text || '').trim().slice(0, 200);
    if (!t) return true;
    if (!o.online()) { o.tell('Not connected right now: your message was not sent.'); return false; }
    wrote.push(t);
    if (wrote.length > 10) wrote.shift();
    o.send({ type: 'chat', text: t, ...(to && !t.startsWith('/') ? { to } : {}) });
    return true;
  }

  button.addEventListener('click', () => open(box.hidden), { signal });
  box.querySelector('.tw-x').onclick = () => open(false);
  box.querySelector('form').onsubmit = e => { e.preventDefault(); if (say(input.value)) input.value = ''; };
  toBox.onchange = () => { to = toBox.value; people(); input.focus({ preventScroll: true }); };
  quick.onclick = e => { const b = e.target.closest('[data-q]'); if (b) { say(b.dataset.q); input.focus({ preventScroll: true }); } };
  // what is typed here is not the table's shortcuts
  for (const t of ['keydown', 'keyup', 'keypress']) box.addEventListener(t, e => { if (t === 'keydown' && e.key === 'Escape') { e.preventDefault(); open(false); } e.stopPropagation(); });
  paint();

  return {
    show, history,
    /** {"type":"talk"}: AIs that talk sit here, and these are your deals with them. */
    talk(m) {
      if (!m) return;
      ais = m.ais || []; deals = m.deals || [];
      button.hidden = false;
      people(); paint();
    },
    toggle: () => { if (!button.hidden) open(box.hidden); },
    /** A friend is at this table: from now on there is somebody to talk to. */
    ready() { if (!button.hidden) return; button.hidden = false; o.send({ type: 'chat', log: true }); },
    /** Connected (again): what was said before, or meanwhile. */
    again() { o.send({ type: 'chat', log: true }); },   // (also when nobody is known to talk yet: the answer says so)
    destroy() { box.remove(); pops.remove(); },
  };
}
