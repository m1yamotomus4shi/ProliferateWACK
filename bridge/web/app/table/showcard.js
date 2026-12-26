// Proliferate fork: a card somebody else plays, shown to you for a few seconds with what it does, in lines you can take in at
// a glance (cardlines.js) and its words explained (glossary.js). The same panel answers "Show everyone" and a ping, so a
// player can explain a card to the table. It never stops the game or takes a key; a tap opens the card's details.
// GPL-3.0-or-later; see NOTICE.md.
import { esc, icon, manaPips, richText, readableTypes } from './util.js';
import { explainHtml } from './glossary.js';
import { linesHtml, youMeans } from './cardlines.js';

export const SHOWS = [['all', 'Every card'], ['new', 'Only the first time'], ['off', 'Never']];
const KEEP = 12;

/** How long it takes to read: 4 to 11 seconds. */
export const readMs = text => Math.min(11000, Math.max(4000, 2600 + String(text || '').length * 32));

/** o: {root, inspect, imageUrl(c), cachedUrl(c), typeLine(c), mode(), busy(), instant(), names(it) -> targets, signal} */
export function createShowCard(o) {
  const box = document.createElement('aside');
  box.className = 'tw-show'; box.hidden = true;
  box.setAttribute('role', 'status'); box.setAttribute('aria-live', 'polite');
  o.root.append(box);
  const list = [], known = new Set();
  let at = -1, timer = 0, until = 0, held = false;

  const textOf = c => o.inspect.textFor(c) || '';
  function draw() {
    const x = list[at];
    if (!x) return;
    const c = x.c, text = textOf(c), pic = o.cachedUrl(c), you = youMeans(text, x.who);
    const words = explainHtml(c, text, richText, 4);
    box.innerHTML = `<header><span><b>${esc(x.who)}</b> ${x.how}</span>
        ${list.length > 1 ? `<button class="tw-show-nav" data-go="-1" ${at ? '' : 'disabled'} aria-label="The card before" title="The card before">‹</button><button class="tw-show-nav" data-go="1" ${at < list.length - 1 ? '' : 'disabled'} aria-label="The next card" title="The next card">›</button>` : ''}
        <button class="tw-show-x" aria-label="Close" title="Close">${icon('close')}</button></header>
      <div class="tw-show-main"><div class="tw-show-pic">${pic ? `<img src="${esc(pic)}" alt="">` : ''}</div>
        <div class="tw-show-txt"><div class="tw-show-name"><b>${esc(c.name)}</b>${manaPips(c.manaCost || '')}</div>
          <div class="tw-ins-type">${esc(o.typeLine(c))}${c.power != null ? ` · ${esc(c.power)}/${esc(c.toughness)}` : ''}</div>
          ${x.to?.length ? `<div class="tw-show-to">Aimed at <b>${x.to.map(esc).join('</b>, <b>')}</b></div>` : ''}
          ${you ? `<div class="tw-show-you">“You” on this card means <b>${esc(you)}</b>.</div>` : ''}
          <div class="tw-show-lines">${text ? linesHtml(c, readableTypes(text), richText) : '<p class="tw-dim">No rules text: it is only what you see.</p>'}</div>
          ${words}</div></div>`;
    const t = box.querySelector('.tw-show-txt');
    t.classList.toggle('tw-more', t.scrollHeight > t.clientHeight + 2);
    place();
  }
  /** Beside or under the music player, never over it (musicbox.js; YouTube's player has to stay in view). */
  function place() {
    box.style.left = box.style.top = '';
    const m = document.querySelector('.mb'), a = m?.getClientRects().length ? m.getBoundingClientRect() : null, b = box.getBoundingClientRect(), R = o.root.getBoundingClientRect();
    if (!a || a.right <= b.left || a.left >= b.right || a.bottom <= b.top || a.top >= b.bottom) return;
    if (a.right + 8 + b.width <= R.right) box.style.left = `${a.right - R.left + 8}px`;
    else if (a.bottom + 8 + b.height <= R.bottom) box.style.top = `${a.bottom - R.top + 8}px`;
  }
  function tick() {
    clearTimeout(timer);
    if (box.hidden) return;
    const left = until - Date.now();
    if (held) { until = Date.now() + 2500; timer = setTimeout(tick, 400); } else if (left <= 0) hide(); else timer = setTimeout(tick, left);
  }
  function hide() { clearTimeout(timer); if (box.hidden) return; box.hidden = true; box.classList.remove('tw-in'); }

  /** who plays / shows card c. how: the words after the name. force: also when the setting is off (somebody shows it on purpose). */
  function show(c, who, how, { to = [], force = false } = {}) {
    if (!c?.name || c.name === '(hidden)' || c.faceDown || !who) return;
    const mode = o.mode(), seen = known.has(c.name);
    known.add(c.name);
    if (!force && (mode === 'off' || mode === 'new' && seen || o.instant())) return;
    const x = { c, who, how, to };
    list.push(x);
    if (list.length > KEEP) list.shift();
    if (!force && o.busy()) { at = list.length - 1; return; }   // you are choosing on the board: not over it (‹ finds it again)
    at = list.length - 1;
    box.hidden = false;
    draw();
    box.classList.remove('tw-in'); void box.offsetWidth; box.classList.add('tw-in');
    until = Date.now() + readMs(textOf(c)); held = false;
    tick();
    const again = () => { if (list[at] === x && !box.hidden) { draw(); until = Math.max(until, Date.now() + readMs(textOf(c)) - 800); tick(); } };
    o.inspect.fetchOracle(c, again);
    if (!o.cachedUrl(c)) o.imageUrl(c).then(u => { if (u) again(); }, () => {});
  }

  box.addEventListener('pointerenter', ev => { if (ev.pointerType === 'mouse') held = true; });
  box.addEventListener('pointerleave', () => { held = false; until = Math.max(until, Date.now() + 1200); tick(); });
  box.addEventListener('click', ev => {
    ev.stopPropagation();
    const go = ev.target.closest('[data-go]');
    if (go) { at = Math.max(0, Math.min(list.length - 1, at + Number(go.dataset.go))); draw(); until = Date.now() + readMs(textOf(list[at].c)); tick(); return; }
    if (ev.target.closest('.tw-show-x')) { hide(); return; }
    const c = list[at]?.c; hide();
    if (c) o.inspect.openPin(c);
  });
  o.signal?.addEventListener('abort', () => clearTimeout(timer));
  return { show, hide, get open() { return !box.hidden; }, destroy() { clearTimeout(timer); box.remove(); } };
}
