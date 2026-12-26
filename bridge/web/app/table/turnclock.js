// Proliferate fork: the turn clock (the host turns it on in the room): how long the table has waited for each person in this
// turn, at their portrait. It only shows it: nothing happens when the time is over. The server counts
// (WebSocketServer.clock), this page only ticks in between. GPL-3.0-or-later; see NOTICE.md.
import { esc } from './util.js';

const HOURGLASS = '<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4 2h8M4 14h8M5 2c0 4 6 4 6 6s-6 2-6 6M11 2c0 4-6 4-6 6s6 2 6 6"/></svg>';
const FROM = 10000;   // a quick answer needs no clock
export const clockText = ms => { const s = Math.max(0, Math.floor(ms / 1000)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`; };

/** o: {root, signal, anchor(name), me() -> your name, over() -> the game is over} */
export function createTurnClock(o) {
  const { root, signal } = o;
  const people = new Map();   // name -> {ms, on, at, limit, el}
  let timer = 0;
  const spent = p => p.ms + (p.on ? performance.now() - p.at : 0);

  function draw() {
    let ticking = false;
    const R = root.getBoundingClientRect();
    for (const [name, p] of people) {
      const ms = spent(p), a = ms >= FROM && !o.over() ? o.anchor(name) : null, r = a?.getClientRects().length ? a.getBoundingClientRect() : null;
      ticking ||= p.on;
      if (!r) { if (p.el) p.el.hidden = true; continue; }
      if (!p.el) { p.el = document.createElement('div'); p.el.className = 'tw-clock'; root.append(p.el); }
      const late = ms > p.limit * 1000, text = clockText(ms), who = name === o.me() ? 'You have' : `${name} has`;
      p.el.hidden = false;
      if (p.el.dataset.t !== text) {
        p.el.dataset.t = text;
        p.el.innerHTML = `${HOURGLASS}${text}`;
        p.el.title = `${who} taken ${text} in this turn. The table's clock is ${clockText(p.limit * 1000)}; it only shows the time.`;
      }
      p.el.classList.toggle('tw-late', late);
      p.el.classList.toggle('tw-off', !p.on);
      p.el.style.left = r.left + r.width / 2 - R.left + 'px';
      p.el.style.top = r.bottom - R.top + 'px';
    }
    if (ticking && !timer) timer = setInterval(draw, 500);
    if (!ticking && timer) { clearInterval(timer); timer = 0; }
  }
  /** {"type":"clock","name","on","ms","limit"}; limit 0 = the host turned it off. */
  function take(m) {
    if (!m || typeof m.name !== 'string') return;
    const old = people.get(m.name);
    if (!(m.limit > 0)) { old?.el?.remove(); people.delete(m.name); draw(); return; }
    // another turn: everybody starts at zero, also those the table does not wait for
    if (old && m.ms < spent(old) - 1500) for (const [n, p] of people) if (n !== m.name) { p.el?.remove(); people.delete(n); }
    people.set(m.name, { ms: Number(m.ms) || 0, on: !!m.on, at: performance.now(), limit: Number(m.limit), el: old?.el });
    draw();
  }
  function turn() { for (const [n, p] of people) if (!p.on) { p.el?.remove(); people.delete(n); } }
  signal.addEventListener('abort', () => clearInterval(timer));
  return { take, turn, draw };
}
