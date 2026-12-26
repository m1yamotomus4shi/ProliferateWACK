// Proliferate fork: the cards an opponent holds, as a fan of card backs at the edge of their board (PC). GPL-3.0-or-later; see NOTICE.md.
// Only the number of cards is known here (handSize), and only that is shown: it is always the middle back that leaves, whichever card it was.
import { icon } from './util.js';

const RATIO = 1.4, DRAWN = 20, BADGE_FROM = 6, MIN_W = 28;
const clamp = (a, x, b) => Math.max(a, Math.min(b, x));

/** Where n backs of width w go in `room` px: from the middle of the fan, with the space between them. */
export function fan(n, w, room, sagMax) {
  if (n < 2) return { dx: 0, S: 0, at: n ? [{ x: 0, y: 0, r: 0 }] : [] };
  const S = Math.min(.44 * w * (n - 1), 4.6 * w, room - 1.2 * w), dx = S / (n - 1);
  const half = Math.min(2.6 * (n - 1), Math.atan(4 * sagMax / Math.max(S, 1)) * 180 / Math.PI, 16), sag = S * Math.tan(half * Math.PI / 180) / 4;
  return { dx, S, at: Array.from({ length: n }, (_, i) => { const t = i / (n - 1) * 2 - 1; return { x: t * S / 2, y: -sag * t * t, r: -t * half }; }) };
}
/** The widest card (want … MIN_W) whose fan is readable in `room`; null when there is none. */
export function fit(n, want, room) {
  for (let w = want; w >= MIN_W; w -= 2) { const f = fan(n, w, room, w * RATIO * .15); if (room >= 1.2 * w && (n < 2 || f.dx >= Math.max(3, .1 * w))) return { ...f, w }; }
  return null;
}

export function createHands(ctx, { root, still }) {
  const seen = new Map();      // player -> { n, spells, grave }: what the last board said
  const middles = new Map();   // player -> where the back that leaves was
  const on = () => ctx.settings.hands !== false && !root.matches('.tw-m, .tw-p2, .tw-touch') && innerWidth >= 1000;

  function lay(box, n, f, depth, pile) {
    const want = Math.min(n, DRAWN), h = f.w * RATIO, backs = [...box.querySelectorAll('i')], fresh = [];
    while (backs.length > want) backs.splice(backs.length >> 1, 1)[0].remove();
    while (backs.length < want) { const e = document.createElement('i'); box.append(e); backs.push(e); fresh.push(e); }
    backs.forEach((e, i) => { const p = f.at[i]; e.style.transform = `translate(${p.x.toFixed(1)}px, ${(depth - h + p.y).toFixed(1)}px) rotate(${p.r.toFixed(2)}deg)`; });
    if (!pile || !fresh.length || still()) return;
    const turned = box.classList.contains('tw-hf-side');
    fresh.map(e => e.getBoundingClientRect()).forEach((a, i) => {   // from the library
      let dx = pile.left + pile.width / 2 - a.left - a.width / 2, dy = pile.top + pile.height / 2 - a.top - a.height / 2;
      if (turned) [dx, dy] = [dy, -dx];
      fresh[i].animate([{ translate: `${dx}px ${dy}px`, scale: '.45', opacity: 0 }, { opacity: 1, offset: .25 }, { translate: '0 0', scale: '1', opacity: 1 }],
        { duration: 320, delay: Math.min(i, 9) * 70, easing: 'cubic-bezier(.2,.8,.2,1)', fill: 'backwards' });
    });
  }

  /** Where this player's fan can be: hanging from the top edge between the life total and the counters, else from the right
      edge under the command box, else nowhere (the number is still there). Only reads. */
  function plan(panel, n) {
    if (!on() || !n || !panel || panel.hidden || !panel.offsetWidth || panel.classList.contains('tw-out')) return null;
    const P = panel.getBoundingClientRect(), q = s => [...panel.querySelectorAll(s)].map(e => e.getBoundingClientRect()).filter(r => r.width);
    const left = Math.max(...q('.tw-opp-head > :not(.tw-opp-stats)').map(r => r.right)) - P.left + 10, right = Math.min(P.right, ...q('.tw-opp-stats').map(r => r.left)) - P.left - 10;
    const deepest = Math.min(...q('.tw-oppfield .tw-card').map(r => r.top), P.bottom - 4) - P.top - 7, want = Math.round(clamp(40, innerWidth * .034, 76)), k = Math.min(n, DRAWN);
    let depth = Math.min(deepest, want * RATIO * .8), f = depth >= 26 && Number.isFinite(left) ? fit(k, Math.min(want, Math.round(depth * 1.15)), right - left) : null;
    if (f) { const half = (f.S + 1.2 * f.w) / 2; return { f, depth: Math.min(depth, f.w * RATIO * .8), side: false, at: clamp(left + half, P.width / 2, right - half) - 1, top: '' }; }
    const c = q('.tw-opp-cmd')[0]; if (!c) return null;
    const a = c.bottom - P.top + 8; depth = Math.min(P.right - c.left - 6, want * RATIO * .8);
    f = fit(k, Math.min(want, Math.round(depth * 1.15)), P.height - 14 - a);
    if (!f || q('.tw-oppfield .tw-card').some(r => r.right > P.right - depth - 6 && r.bottom > P.top + a)) return null;
    return { f, depth: Math.min(depth, f.w * RATIO * .8), side: true, at: P.width - 3, top: a + (f.S + 1.2 * f.w) / 2 + 'px' };
  }

  function board(panel, name, n, p, pile) {
    let box = panel?.querySelector(':scope > .tw-handfan');
    if (!p) { box?.remove(); return; }
    if (!box) { box = document.createElement('div'); box.className = 'tw-handfan'; box.innerHTML = '<b></b>'; box.setAttribute('aria-hidden', 'true'); panel.querySelector('.tw-opp-head').after(box); }
    const W = p.f.S + 1.2 * p.f.w, b = box.firstChild;
    box.dataset.tip = `${name}: ${n} card${n === 1 ? '' : 's'} in hand`;
    box.classList.toggle('tw-hf-side', p.side);
    Object.assign(box.style, { width: W + 'px', height: p.depth + 'px', left: p.at - W / 2 + 'px', top: p.top });
    box.style.setProperty('--hw', p.f.w + 'px');
    b.textContent = n; b.hidden = n < BADGE_FROM;
    lay(box, n, p.f, p.depth, pile);
  }

  /** The small one on a player's tab, instead of the hand sign. */
  function tab(t, n, out, sleeve) {
    const hand = t?.querySelector('.tw-otab-hand'); if (!hand) return;
    let box = hand.querySelector('.tw-handmini');
    if (!on() || !n || out) { if (hand.classList.contains('tw-hm')) { hand.classList.remove('tw-hm'); hand.innerHTML = `${icon('hand')}${n}`; } return; }
    if (box && box.dataset.n === `${n}` && box.dataset.sleeve === sleeve) return;
    if (!box) { hand.innerHTML = '<span class="tw-handmini"></span><span class="tw-hm-n"></span>'; box = hand.firstChild; hand.classList.add('tw-hm'); }
    hand.lastChild.textContent = n; box.dataset.n = n; box.dataset.sleeve = sleeve;
    if (sleeve) box.style.setProperty('--sleeve', sleeve); else box.style.removeProperty('--sleeve');
    const w = 17, k = Math.min(n, DRAWN), f = { ...fan(k, w, Math.min(4.5 * (k - 1), 30) + 1.2 * w, 3), w };
    box.style.width = f.S + 1.15 * w + 'px'; box.style.setProperty('--hw', w + 'px'); lay(box, n, f, 21);
  }

  /** A back that leaves the hand: to the stack, or to the graveyard. */
  function fly(from, goal, back, small) {
    const R = root.getBoundingClientRect(), g = document.createElement('div'); g.className = 'tw-handghost'; g.style.backgroundImage = back;
    Object.assign(g.style, { left: from.left - R.left + 'px', top: from.top - R.top + 'px', width: from.width + 'px', height: from.height + 'px' });
    root.append(g);
    const dx = goal.left + goal.width / 2 - from.left - from.width / 2, dy = goal.top + Math.min(goal.height / 2, 90) - from.top - from.height / 2, gone = () => g.remove();
    g.animate([{ translate: '0 0', scale: '1' }, { translate: '0 16px', scale: '1.06', offset: .2 }, { translate: `${dx}px ${dy}px`, scale: small ? '.35' : '1.25', opacity: small ? .2 : 1 }],
      { duration: small ? 300 : 380, easing: 'cubic-bezier(.4,0,.6,1)', fill: 'forwards' }).finished.then(gone, gone);
  }

  /** After each new board; once more when its cards have stopped moving (a card on its way is measured where it is). */
  let later = 0;
  function draw(settled = false) {
    const s = ctx.state; if (!s) return;
    if (settled !== true) { clearTimeout(later); later = setTimeout(() => { if (root.isConnected) draw(true); }, 600); }
    const all = (s.players || []).filter(p => p.name !== ctx.me).map(p => {
      const panel = root.querySelector(`.tw-opp[data-name="${CSS.escape(p.name)}"]`), n = p.eliminated ? 0 : p.handSize ?? 0;
      const was = seen.get(p.name), spells = (s.stack || []).filter(x => x.spell && x.controller === p.name).map(x => x.id), grave = (p.graveyard || []).length;
      const mid = panel?.querySelectorAll('.tw-handfan > i'), m = mid?.length ? mid[mid.length >> 1] : null;
      seen.set(p.name, { n, spells, grave });
      return { p, n, panel, was, spells, grave, from: m?.getBoundingClientRect(), back: m && getComputedStyle(m).backgroundImage, plan: plan(panel, n),
        keep: settled !== true && !!mid?.length,
        pile: was && n > was.n && (panel?.querySelector('.tw-sl-pile i') || panel?.querySelector('[data-zone="library"]'))?.getBoundingClientRect() };
    });
    for (const x of all) {
      const box = x.keep && x.panel.querySelector(':scope > .tw-handfan'), jump = box && x.n && on() && (!x.plan || x.plan.side !== box.classList.contains('tw-hf-side'));
      if (!jump) board(x.panel, x.p.name, x.n, x.plan, x.pile || null);   // (to the other edge only when all lies still)
      tab(root.querySelector(`.tw-otab[data-name="${CSS.escape(x.p.name)}"]`), x.n, x.p.eliminated, x.panel?.style.getPropertyValue('--sleeve') || '');
      if (x.from) middles.set(x.p.name, x.from); else middles.delete(x.p.name);
      if (!x.was || !x.from?.width || x.n >= x.was.n || still()) continue;
      const cast = x.spells.some(id => !x.was.spells.includes(id)), goal = root.querySelector('.tw-stack')?.getBoundingClientRect();
      if (cast) { if (goal?.width) fly(x.from, goal, x.back, false); }
      else if (x.grave > x.was.grave) { const g = x.panel.querySelector('[data-zone="graveyard"]')?.getBoundingClientRect(); if (g?.width) for (let i = 0; i < Math.min(3, x.was.n - x.n, x.grave - x.was.grave); i++) setTimeout(() => fly(x.from, g, x.back, true), i * 80); }
    }
  }
  return { draw, /** Where a card this player just put on the table was held; null when no hand is drawn. */ from: name => middles.get(name) || null };
}
