// Proliferate fork: talking to your friends during a match. The Chat button (or C) opens a small window with what was said, a
// line to type in and a few ready answers. While it is closed, a new message shows up at the table with its writer's name and
// the button counts what you haven't read. The host's app passes everything on (OnlineHost.addChat). GPL-3.0-or-later; see NOTICE.md.
import { esc } from './util.js';
import { QUICK_CHAT, said } from '../common/lobby.js';

const MAX = 40, SHOW_MS = 8000;

/** o: {root, button, send, online(), tell(text), me() -> your name, sound(), still(), signal} */
export function createChat(o) {
  const { root, button, signal } = o;
  const box = document.createElement('section');
  box.className = 'tw-chat';
  box.hidden = true;
  box.setAttribute('aria-label', 'Chat with the table');
  box.innerHTML = `<header><b>Chat</b><button type="button" class="tw-x" aria-label="Close the chat">×</button></header>
    <div class="tw-chat-log" role="log" aria-live="polite"></div>
    <div class="tw-chat-quick">${QUICK_CHAT.map(q => `<button type="button" data-q="${esc(q)}">${esc(q)}</button>`).join('')}</div>
    <form><input type="text" maxlength="200" placeholder="Write to everyone…" aria-label="Message to everyone at the table" autocomplete="off"><button type="submit" class="tw-btn">Send</button></form>`;
  const pops = document.createElement('div');
  pops.className = 'tw-chat-pops';
  pops.setAttribute('aria-live', 'polite');
  root.append(box, pops);   // over the question windows too: they can stay open for a while
  const log = box.querySelector('.tw-chat-log'), input = box.querySelector('input');
  const badge = button.querySelector('.tw-chat-n');
  let list = [], unread = 0;
  const wrote = [];   // what I just wrote: at the table my name may be another one than in the room ("Gus 2")
  /** Just above the hand, whatever its height is. */
  const place = () => {
    const mid = root.querySelector('.tw-mid'), R = root.getBoundingClientRect(), up = mid ? Math.max(8, R.bottom - mid.getBoundingClientRect().bottom + 8) : 216;
    // the music box floats over the table where the player left it: beside it, not under it
    const m = document.querySelector('.mb')?.getBoundingClientRect(), top = R.bottom - up - 360, beside = m && m.left - R.left < 200 && m.bottom > top && m.top < R.bottom - up && m.right - R.left + 340 < R.width;
    for (const e of [box, pops]) { e.style.bottom = up + 'px'; e.style.left = beside ? m.right - R.left + 8 + 'px' : ''; }
  };

  const line = m => `<p class="${m.mine ? 'tw-chat-me' : ''}"><b>${esc(m.from || 'Friend')}</b> ${said(m.text)}</p>`;
  function paint() {
    log.innerHTML = list.length ? list.map(line).join('') : '<p class="tw-dim">No messages yet. Everyone at the table can read what you write.</p>';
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
    paint();
    input.focus({ preventScroll: true });
  }
  /** One new message. */
  function show(m) {
    if (!m || !m.text || list.some(x => x.at === m.at && x.from === m.from && x.text === m.text)) return;
    const i = wrote.indexOf(m.text), mine = m.from === o.me() || i >= 0;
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
      p.innerHTML = `<b>${esc(m.from || 'Friend')}</b> ${said(m.text)}`;
      p.onclick = () => open(true);
      pops.append(p);
      while (pops.children.length > 3) pops.firstChild.remove();
      setTimeout(() => p.remove(), SHOW_MS);
    }
    if (!mine) o.sound();
    paint();
  }
  /** What was said before this table opened (the room, a reload): nothing to announce. */
  function history(all) {
    list = (Array.isArray(all) ? all : []).filter(m => m && m.text).slice(-MAX).map(m => ({ ...m, mine: m.from === o.me() || list.some(x => x.mine && x.at === m.at) }));
    paint();
  }
  /** False when it could not be sent (what was typed stays). */
  function say(text) {
    const t = String(text || '').trim().slice(0, 200);
    if (!t) return true;
    if (!o.online()) { o.tell('Not connected right now: your message was not sent.'); return false; }
    wrote.push(t);
    if (wrote.length > 10) wrote.shift();
    o.send({ type: 'chat', text: t });
    return true;
  }

  button.addEventListener('click', () => open(box.hidden), { signal });
  box.querySelector('.tw-x').onclick = () => open(false);
  box.querySelector('form').onsubmit = e => { e.preventDefault(); if (say(input.value)) input.value = ''; };
  box.querySelector('.tw-chat-quick').onclick = e => { const b = e.target.closest('[data-q]'); if (b) { say(b.dataset.q); input.focus({ preventScroll: true }); } };
  // what is typed here is not the table's shortcuts
  for (const t of ['keydown', 'keyup', 'keypress']) box.addEventListener(t, e => { if (t === 'keydown' && e.key === 'Escape') { e.preventDefault(); open(false); } e.stopPropagation(); });
  paint();

  return {
    show, history, toggle: () => { if (!button.hidden) open(box.hidden); },
    /** A friend is at this table: from now on there is somebody to talk to. */
    ready() { if (!button.hidden) return; button.hidden = false; o.send({ type: 'chat', log: true }); },
    /** Connected (again): what was said before, or meanwhile. */
    again() { if (!button.hidden) o.send({ type: 'chat', log: true }); },
    destroy() { box.remove(); pops.remove(); },
  };
}
