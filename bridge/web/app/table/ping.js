// Proliferate fork: pointing at a card so everyone at the table looks at it ("ping"). Mouse 3 (the middle button) on a
// card, G with the pointer over it, or the Ping button and then a card (touch). The server passes it on only to the players
// whose board shows that card (WebSocketServer.pingCard). GPL-3.0-or-later; see NOTICE.md.
import { esc, icon } from './util.js';

export const PING_BUTTONS = [['1', 'Mouse 3 (middle click)'], ['3', 'Mouse 4 (back)'], ['4', 'Mouse 5 (forward)'], ['off', 'Off']];
/** The mouse button that pings (MouseEvent.button), or -1. Mouse 3 unless the player chose another. */
export const pingButton = settings => { const v = String(settings?.pingButton ?? '1'); return v === 'off' ? -1 : /^[134]$/.test(v) ? Number(v) : 1; };

const SHOW_MS = 2600, MAX = 8;
// one colour for each player, always the same one at every table
const COLOURS = ['#ffd166', '#5cc8ff', '#ff7a90', '#7be495', '#c79bff', '#ff9f5a'];
const colourOf = name => COLOURS[[...String(name)].reduce((n, c) => (n * 31 + c.codePointAt(0)) >>> 0, 7) % COLOURS.length];

/** o: {root, button, send, locate(cardId) -> element, card(cardId), isMine(cardId): in my hand, tell(text), log(text), sound(), still(), settings(), signal} */
export function createPing(o) {
  const { root, button, signal } = o;
  const layer = document.createElement('div');
  layer.className = 'tw-ping-layer';
  root.append(layer);
  const say = document.createElement('p');   // for screen readers: the rings say nothing to them
  say.className = 'tw-ping-say';
  say.setAttribute('role', 'status');
  layer.append(say);
  const live = new Set();
  let frame = 0, armed = false, last = 0;

  function follow() {
    frame = 0;
    const now = performance.now(), R = layer.getBoundingClientRect();
    for (const p of live) {
      if (now > p.until) { p.el.remove(); live.delete(p); continue; }
      const t = o.locate(p.card), r = t?.getClientRects().length ? t.getBoundingClientRect() : null;
      p.el.hidden = !r;
      if (!r) continue;
      const size = Math.max(56, Math.min(r.width, r.height) * 1.3);
      p.el.style.transform = `translate(${r.left + r.width / 2 - R.left}px, ${r.top + r.height / 2 - R.top}px)`;
      p.el.style.setProperty('--ps', size + 'px');
      p.el.classList.toggle('tw-ping-low', r.top - R.top < 90);   // no room for the name above it
      // the words stay whole on the screen beside a card at the edge
      const x = r.left + r.width / 2 - R.left, half = (p.wide ||= p.el.lastElementChild.offsetWidth) / 2 + 6;
      p.el.lastElementChild.style.left = `${half * 2 < R.width ? Math.max(half - x, Math.min(R.width - half - x, 0)) : 0}px`;
    }
    if (live.size) frame = requestAnimationFrame(follow);
  }

  function show(m) {
    if (!m || m.card == null) return;
    const name = o.card(m.card)?.name, card = name && name !== '(hidden)' ? name : 'a face-down card', who = m.mine ? 'You' : m.by || 'Someone';
    for (const p of live) if (p.card === m.card && p.by === who) { p.el.remove(); live.delete(p); }
    if (live.size >= MAX) { const old = live.values().next().value; old.el.remove(); live.delete(old); }
    const el = document.createElement('div');
    el.className = 'tw-ping' + (o.still() ? ' tw-ping-still' : '');
    el.style.setProperty('--pc', colourOf(m.by));
    el.innerHTML = `<i></i><i></i><i></i><span><b>${esc(who)}:</b> ${esc(card)}</span>`;
    layer.append(el);
    live.add({ el, card: m.card, by: who, until: performance.now() + SHOW_MS });
    say.textContent = `${who} pinged ${card}`;
    o.log(`${who} pinged ${card}`);
    o.sound();
    if (!frame) frame = requestAnimationFrame(follow);
  }

  function ping(e) {
    const c = e?._card;
    if (!c || c.id == null) { o.tell('Point at a card to ping it.'); return; }
    if (o.isMine(c.id)) { o.tell("Only you can see your hand, so there is nothing to ping for the others."); return; }
    const now = Date.now();
    if (now - last < 500) return;   // the server's limit
    last = now;
    o.send({ type: 'ping', card: c.id });
  }

  const cardAt = ev => ev.target?.closest?.('.tw-card');
  // the middle button starts the browser's scrolling and the side buttons go back a page: not over a card
  addEventListener('mousedown', ev => { if (ev.button === pingButton(o.settings()) && root.contains(ev.target) && cardAt(ev)) ev.preventDefault(); }, { capture: true, signal });
  addEventListener('mouseup', ev => {
    if (ev.button < 1 || ev.button !== pingButton(o.settings()) || !root.contains(ev.target)) return;
    const e = cardAt(ev);
    if (!e) return;
    ev.preventDefault(); ev.stopImmediatePropagation();
    ping(e);
  }, { capture: true, signal });

  // the button: the next card you tap is pinged instead of played
  function arm(on) {
    armed = on;
    root.classList.toggle('tw-pinging', on);
    button.classList.toggle('tw-on', on);
    button.setAttribute('aria-pressed', String(on));
    if (on) o.tell('Ping: pick the card everyone should look at.');
  }
  button.addEventListener('click', () => arm(!armed), { signal });
  const swallow = ev => {
    if (!armed || !root.contains(ev.target) || ev.target.closest('button') && !cardAt(ev)) return;
    ev.preventDefault(); ev.stopImmediatePropagation();
    if (ev.type !== 'click') return;
    const e = cardAt(ev);
    arm(false);
    if (e) ping(e);
  };
  for (const t of ['pointerdown', 'pointerup', 'mousedown', 'mouseup', 'click']) addEventListener(t, swallow, { capture: true, signal });
  addEventListener('keydown', ev => { if (armed && ev.key === 'Escape') { ev.preventDefault(); ev.stopImmediatePropagation(); arm(false); } }, { capture: true, signal });

  return { show, ping, destroy() { cancelAnimationFrame(frame); layer.remove(); } };
}
export const PING_ICON = icon('ping');
