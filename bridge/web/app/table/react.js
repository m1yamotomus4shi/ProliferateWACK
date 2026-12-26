// Proliferate fork: a quick word to the table without typing. Your own portrait opens a small window with eight of them; what
// a player says shows for a moment in a speech bubble at their portrait. Each player can be muted, for you alone. The server
// passes it on (WebSocketServer.react) and knows the same eight words. The faces are drawn here. GPL-3.0-or-later; see NOTICE.md.
import { esc } from './util.js';

const eyes = '<circle cx="9" cy="10.5" r="1.3" fill="currentColor" stroke="none"/><circle cx="15" cy="10.5" r="1.3" fill="currentColor" stroke="none"/>';
const face = inner => `<svg class="tw-mien" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="9.6"/>${inner}</svg>`;
export const WORDS = {
  hello: ['Hello!', face(`${eyes}<path d="M7.8 14.2c1.8 3 6.6 3 8.4 0"/>`)],
  nice: ['Nice one!', face('<path d="M7.4 11c.6-1.3 2.4-1.3 3 0M13.6 11c.6-1.3 2.4-1.3 3 0M7.4 13.8h9.2c-.5 5-8.7 5-9.2 0z"/>')],
  wow: ['Wow!', face(`${eyes}<path d="M7.4 7.4 9.8 6.8M16.6 7.4 14.2 6.8"/><ellipse cx="12" cy="15.6" rx="2.1" ry="2.7"/>`)],
  oops: ['Oops', face(`${eyes}<path d="M7.6 15.400l1.5-1.2 1.5 1.2 1.4-1.2 1.5 1.2 1.4-1.2 1.5 1.2"/>`)],
  think: ['Let me think…', face('<circle cx="10" cy="9.8" r="1.3" fill="currentColor" stroke="none"/><circle cx="16" cy="9.8" r="1.3" fill="currentColor" stroke="none"/><path d="M9.5 15.200l5-.8M7.6 7.200l3-.9"/>')],
  thanks: ['Thank you!', face('<path d="M7.2 10.200c.6 1.2 2.6 1.2 3.2 0M13.6 10.200c.6 1.2 2.6 1.2 3.2 0M8.4 14.400c1.6 2.4 5.6 2.4 7.2 0"/>')],
  sorry: ['Sorry!', face(`${eyes}<path d="M7 8.200l3-1.200M17 8.200l-3-1.200M8.4 16.600c1.6-2.2 5.6-2.2 7.2 0"/>`)],
  gg: ['Good game!', face(`${eyes}<path d="M7.8 14.200c1.8 3 6.6 3 8.4 0M8 5.400l1.4-3 2.6 2 2.6-2 1.4 3"/>`)],
};
const SHOW_MS = 4200;

/** o: {root, signal, send, anchor(name) -> element, online(), enabled() -> friends are here, picking() -> the
 *  game asks for a player now, on() -> show what others say, still(), sound(), log(text), tell(text)} */
export function createReact(o) {
  const { root, signal } = o;
  const layer = document.createElement('div');
  layer.className = 'tw-says';
  layer.setAttribute('aria-live', 'polite');
  const menu = document.createElement('div');
  menu.className = 'tw-saymenu';
  menu.hidden = true;
  menu.setAttribute('role', 'dialog');
  menu.setAttribute('aria-label', 'Say something to the table');
  root.append(layer, menu);
  const live = new Map(), heard = new Set(), muted = new Set();   // by name: the bubble / who said something / who I don't want to hear in this game
  let timer = 0, last = 0;

  /** Beside the portrait, whole on the screen; the point of the bubble stays at the portrait. */
  function put(b, name) {
    const a = o.anchor(name), r = a?.getClientRects().length ? a.getBoundingClientRect() : null, R = root.getBoundingClientRect();
    b.hidden = !r;
    if (!r) return;
    const up = r.top - R.top > R.height / 2, w = b.offsetWidth, x = r.left + r.width / 2 - R.left, left = Math.max(6, Math.min(R.width - w - 6, x - 22));
    b.classList.toggle('tw-say-up', up);
    b.style.left = left + 'px';
    b.style.top = (up ? r.top - R.top - b.offsetHeight - 10 : r.bottom - R.top + 10) + 'px';
    b.style.setProperty('--tip', Math.max(10, Math.min(w - 10, x - left)) + 'px');
  }
  function follow() {
    const now = Date.now();
    for (const [name, b] of live) if (now > b._until) { b.remove(); live.delete(name); } else put(b, name);
    if (!live.size) { clearInterval(timer); timer = 0; }
  }

  /** {"type":"react","r","by","mine"} from the server. */
  function show(m) {
    const w = Object.hasOwn(WORDS, m?.r) && WORDS[m.r], name = String(m?.by || '');
    if (w && name && !m.mine) heard.add(name);
    if (!w || !name || !m.mine && (!o.on() || muted.has(name))) return;
    live.get(name)?.remove();
    const b = document.createElement('div');
    b.className = 'tw-say' + (o.still() ? ' tw-still' : '');
    b.innerHTML = `${w[1]}<span><span class="tw-say-who">${esc(m.mine ? 'You' : name)}: </span>${esc(w[0])}</span>`;
    b._until = Date.now() + SHOW_MS;
    layer.append(b);
    live.set(name, b);
    put(b, name);
    if (!timer) timer = setInterval(follow, 200);
    if (!m.mine) o.sound();
  }

  function paint() {
    const people = [...heard];
    menu.innerHTML = `<div class="tw-saygrid">${Object.entries(WORDS).map(([k, [t, svg]]) => `<button type="button" data-say="${k}">${svg}<span>${esc(t)}</span></button>`).join('')}</div>
      ${o.on() ? people.length ? `<div class="tw-saymute"><span>Mute</span>${people.map(n => `<button type="button" data-mute="${esc(n)}" aria-pressed="${muted.has(n)}">${esc(n)}</button>`).join('')}</div>` : ''
        : '<p class="tw-dim">You have the others\' reactions turned off (Settings).</p>'}`;
  }
  function open(on) {
    if (on === !menu.hidden) return;
    menu.hidden = !on;
    if (!on) return;
    paint();
    const a = o.anchor(null).getBoundingClientRect(), R = root.getBoundingClientRect();
    menu.style.left = Math.max(6, Math.min(R.width - menu.offsetWidth - 6, a.left - R.left)) + 'px';
    menu.style.top = Math.max(6, a.top - R.top - menu.offsetHeight - 10) + 'px';
    menu.querySelector('button').focus({ preventScroll: true });
  }
  function say(k) {
    open(false);
    if (!o.online()) { o.tell('Not connected right now.'); return; }
    if (Date.now() - last < 1500) return;   // the server's limit
    last = Date.now();
    o.send({ type: 'react', r: k });
  }

  menu.addEventListener('click', e => {
    const b = e.target.closest('button');
    if (b?.dataset.say) say(b.dataset.say);
    else if (b?.dataset.mute) {
      const n = b.dataset.mute;
      if (!muted.delete(n)) { muted.add(n); live.get(n)?.remove(); live.delete(n); }
      b.setAttribute('aria-pressed', String(muted.has(n)));
    }
  });
  menu.addEventListener('keydown', e => { if (e.key === 'Escape') { e.preventDefault(); open(false); } e.stopPropagation(); });
  // on the window, before the phone table's own taps: the rest of your panel does what it always did
  addEventListener('click', e => {
    const av = e.target.closest?.('.tw-me .tw-me-av');
    if (!av || !root.contains(av) || !o.enabled() || o.picking()) return;
    e.stopImmediatePropagation(); e.preventDefault();
    open(menu.hidden);
  }, { capture: true, signal });
  addEventListener('pointerdown', e => { if (!menu.hidden && !menu.contains(e.target) && !e.target.closest?.('.tw-me-av')) open(false); }, { capture: true, signal });
  signal.addEventListener('abort', () => clearInterval(timer));
  return { show, close: () => open(false) };
}
