// Proliferate fork: "Change art": every printing of a card, in the app, to pick the one a deck uses (views/labcards.js). The game's own
// list of printings (Printings.java) says which there are, so what is picked is what everybody sees at the table; Scryfall adds the
// pictures and which are foil, borderless, showcase ... The choice is written into the deck list, the way every deck site does it:
// "1 Sol Ring (C21) 263 *F*". GPL-3.0-or-later; see NOTICE.md.
import { esc, dialog, icon, toast } from './ui.js';
import { get } from './api.js';
import { cardImage, scryJson, imageOf } from './images.js';
import { keptProxy, changeProxy } from './proxies.js';
import { makeProxy } from './proxyui.js';

// ------------------------------------------------------------------ the deck list
const FOIL = /\s*\*(?:F|E|F-?Etch|Foil|Etched)\*/gi;

/** One card line of the list with this printing: pick = {set, number, finish: ''|'foil'|'etched'}; set '' = none named. l: that line from /api/check. */
export function printLine(line, l, pick, count = l.count) {
  const eol = /\r$/.test(line) ? '\r' : '', raw = line.replace(/\r$/, '');
  const at = raw.indexOf(l.typed), base = l.typed.split('|')[0].replace(/\+$/, '').trim();
  let head = at >= 0 ? raw.slice(0, at) : '', tail = at >= 0 ? raw.slice(at + l.typed.length) : /\*CMDR\*/.test(raw) ? ' *CMDR*' : '';
  head = head.replace(/\[[A-Za-z0-9]{2,6}(?:[#:][^\]]*)?\]\s*$/, '');                    // "1 [M21] Cultivate"
  if (tail.startsWith('\t')) tail = '';                                                     // a table's columns: count, name, set
  tail = tail.replace(/^\s*[([][A-Za-z0-9]{2,6}[)\]](?:\s+(?![*[#^<])\S+)?/, '').replace(FOIL, '');
  if (count !== l.count || at < 0) head = /\d/.test(head) ? head.replace(/\d+/, count) : `${head}${count} `;
  if (count !== l.count) tail = tail.replace(/^\s+\(?[xX]\s?\d{1,3}\)?(?=\s|$)/, '');      // "Sol Ring x2"
  const print = pick.set ? ` (${pick.set})${pick.number ? ` ${pick.number}` : ''}` : '';
  return `${head}${base}${print}${pick.finish === 'foil' ? ' *F*' : pick.finish === 'etched' ? ' *E*' : ''}${tail}`.replace(/\s+$/, '') + eol;
}

/** The whole list, with that printing for `copies` of the cards on these lines (from /api/check). The rest stays as it is. */
export function changePrinting(text, lines, pick, copies) {
  const all = text.split('\n'), after = new Map();
  let left = Math.min(copies, lines.reduce((n, l) => n + l.count, 0));
  for (const l of lines) {
    const i = l.line - 1, n = Math.min(left, l.count);
    if (!n || all[i] == null) continue;
    left -= n;
    const now = printLine(all[i], l, pick, n);
    if (n === l.count) all[i] = now;
    else { after.set(i, now); all[i] = printLine(all[i], l, { set: l.set || '', number: l.collectorNumber, finish: l.foil ? (/\*E|Etch/i.test(all[i]) ? 'etched' : 'foil') : '' }, l.count - n); }
  }
  return all.flatMap((s, i) => after.has(i) ? [s, after.get(i)] : [s]).join('\n');
}

// ------------------------------------------------------------------ what is special about a printing (Scryfall's words -> ours)
const FOILS = { surgefoil: 'Surge foil', galaxyfoil: 'Galaxy foil', textured: 'Textured foil', ripplefoil: 'Ripple foil', halofoil: 'Halo foil', rainbowfoil: 'Rainbow foil',
  doublerainbow: 'Double rainbow foil', confettifoil: 'Confetti foil', gilded: 'Gilded foil', oilslick: 'Oil slick foil', fracturefoil: 'Fracture foil', raisedfoil: 'Raised foil',
  silverfoil: 'Silver foil', manafoil: 'Mana foil', neonink: 'Neon ink', serialized: 'Serialized' };
export function tagsOf(j) {
  if (!j) return [];
  const fx = j.frame_effects || [], pt = j.promo_types || [], fin = j.finishes || [], out = [];
  if (j.border_color === 'borderless') out.push('Borderless');
  if (fx.includes('showcase')) out.push('Showcase');
  if (fx.includes('extendedart')) out.push('Extended art');
  if (j.full_art) out.push('Full art');
  if (j.textless) out.push('Textless');
  if (j.frame === '1993' || j.frame === '1997') out.push('Old frame');
  if (j.border_color === 'white') out.push('White border');
  for (const [k, v] of Object.entries(FOILS)) if (pt.includes(k)) out.push(v);
  if (j.promo) out.push('Promo');
  if (fin.includes('etched')) out.push('Etched foil');
  if (fin.length && !fin.includes('nonfoil') && !fin.includes('etched')) out.push('Only foil');
  return out;
}
/** Which finishes it was printed in; unknown (no internet) = any. */
export const finishesOf = j => (j && j.finishes ? ['nonfoil', 'foil', 'etched'].filter(f => j.finishes.includes(f)) : ['nonfoil', 'foil']);
const PLAIN = new Set(['White border', 'Only foil', 'Promo']);
export const isSpecial = j => tagsOf(j).some(t => !PLAIN.has(t));
export const isFoil = j => !!j && (j.finishes || []).some(f => f !== 'nonfoil');

const FIN = { nonfoil: 'Normal', foil: 'Foil', etched: 'Etched foil' };
const idOf = p => `${p.scry || String(p.set).toLowerCase()}/${String(p.number || '').toLowerCase()}`;
const CHUNK = 60;

/**
 * The window. card: {name, count, print: {set, collectorNumber} | null, foil}. Answers {set, number, finish, copies}, {set: ''} for
 * "no particular one", {proxy: true} when their own picture for it was made, switched or deleted (nothing to write into the list), or null.
 */
export async function pickPrinting(card) {
  const info = new Map();      // set/number -> Scryfall's card, null = it has none
  const asked = new Set();
  let all = [], shown = [], drawn = 0, sel = null, finish = card.foil ? 'foil' : 'nonfoil', filter = 'all', find = '', closed = false, near = { disconnect() {} }, proxied = false;
  const r = await dialog({
    title: card.name, wide: true,
    body: `<div class="pr">
      <div class="pr-bar"><div class="search">${icon('search', 'sm')}<input type="search" placeholder="Set name or code…" aria-label="Find a set" autocomplete="off" spellcheck="false"></div>
        <div class="seg" role="group" aria-label="Which printings"><button type="button" data-f="all" aria-pressed="true">All</button><button type="button" data-f="foil" aria-pressed="false">Foil</button><button type="button" data-f="special" aria-pressed="false">Special</button></div>
        <span class="small dim pr-n" role="status"></span></div>
      <div class="pr-own"></div>
      <div class="pr-grid" role="group" aria-label="Printings"><div class="row"><span class="spinner"></span><span class="dim">Looking for the printings…</span></div></div>
      <div class="pr-foot"><span class="pr-sel small"></span><div class="seg pr-fin" role="group" aria-label="Finish"></div>
        ${card.count > 1 ? `<label class="small pr-copies">Copies <input type="number" min="1" max="${card.count}" value="${card.count}" aria-label="How many copies get this art"> <span class="dim">of ${card.count}</span></label>` : ''}</div></div>`,
    buttons: [{ label: 'Cancel', value: null }, ...(card.print || card.foil ? [{ label: 'Back to the usual art', value: 'none' }] : []), { label: 'Use this art', value: 'use', kind: 'primary' }],
    onOpen: d => { d.classList.add('pr-dlg'); d.addEventListener('close', () => { closed = true; near.disconnect(); }); start(d); },
  });
  const copies = r ? Math.max(1, Math.min(card.count, Number(r.dialog.querySelector('.pr-copies input')?.value) || card.count)) : 0;
  if (proxied) return { proxy: true };
  if (!r || !r.value) return null;
  if (keptProxy(card.name)?.on) await changeProxy(card.name, { op: 'off' }).catch(() => {});   // the printed art was picked: the proxy steps back, and is kept
  if (r.value === 'none') return { set: '', number: '', finish: '', copies };
  return sel ? { set: sel.set, number: sel.number || '', finish: finish === 'nonfoil' ? '' : finish, copies } : null;

  // (function declarations: they are ready when dialog() calls onOpen)
  function start(d) {
    const $ = s => d.querySelector(s), grid = $('.pr-grid'), use = $('[data-primary]');
    use.disabled = true;
    near = new IntersectionObserver(es => { if (es.some(e => e.isIntersecting)) more(); }, { root: grid, rootMargin: '500px' });
    d.querySelectorAll('[data-f]').forEach(b => b.onclick = async () => {
      filter = b.dataset.f;
      d.querySelectorAll('[data-f]').forEach(x => x.setAttribute('aria-pressed', String(x === b)));
      if (filter !== 'all') { $('.pr-n').textContent = 'Looking…'; for (let i = 0; i < all.length && !closed; i += 75) await learn(all.slice(i, i + 75)); }
      if (!closed) list();
    });
    $('.pr-bar input').oninput = e => { find = e.target.value.trim().toLowerCase(); list(); };
    grid.addEventListener('click', e => { const c = e.target.closest('.pr-card'); if (c) choose(all[+c.dataset.i]); });
    grid.addEventListener('dblclick', e => { if (e.target.closest('.pr-card')) use.click(); });
    $('.pr-fin').addEventListener('click', e => { const b = e.target.closest('[data-v]'); if (b) { finish = b.dataset.v; foot(); } });

    own();
    /** The player's own picture for this card. */
    function own() {
      const p = keptProxy(card.name), box = $('.pr-own');
      box.innerHTML = p ? `<img alt="" src="${esc(p.src)}"><div><b>Your proxy</b><small class="dim">${p.on ? 'This card shows it in all your decks and at the table.' : 'Kept here, not in use.'}</small></div>
          <button type="button" class="btn" data-own="${p.on ? 'off' : 'on'}">${p.on ? 'Show the printed card' : 'Use my proxy'}</button><button type="button" class="btn" data-own="new">Another picture</button><button type="button" class="btn ghost" data-own="delete">Delete proxy</button>`
        : `<div><b>Your own picture</b><small class="dim">Only the art changes, never how the card works.</small></div><button type="button" class="btn" data-own="new">Convert to proxy</button>`;
    }
    const finished = () => { proxied = true; d.close(); };
    $('.pr-own').addEventListener('click', async e => {
      const b = e.target.closest('[data-own]');
      if (!b) return;
      try {
        if (b.dataset.own === 'new') { if (await makeProxy(card.name)) finished(); return; }
        if (b.dataset.own === 'delete' && !b.dataset.sure) { b.dataset.sure = '1'; b.textContent = 'Really delete it?'; return; }
        await changeProxy(card.name, { op: b.dataset.own });
        finished();
      } catch (x) { toast(x.message, 'bad'); }
    });

    get(`/api/deck/printings?name=${encodeURIComponent(card.name)}`).then(a => {
      if (closed) return;
      if (!a.ok) throw new Error(a.error);
      all = a.printings.map((p, i) => ({ ...p, i }));
      const now = card.print && all.find(p => p.set === card.print.set && String(p.number || '') === String(card.print.collectorNumber || ''));
      if (now) all = [now, ...all.filter(p => p !== now)].map((p, i) => ({ ...p, i }));   // the one it has now comes first
      list();
      if (now) choose(all[0], true);
    }).catch(e => { if (!closed) grid.innerHTML = `<p class="dim">${esc(e.message || 'The printings could not be read.')}</p>`; });

    function list() {
      shown = all.filter(p => (!find || `${p.setName} ${p.set}`.toLowerCase().includes(find)) && (filter === 'all' || (filter === 'foil' ? isFoil : isSpecial)(info.get(idOf(p)))));
      drawn = 0;
      near.disconnect();
      grid.replaceChildren();
      grid.scrollTop = 0;
      $('.pr-n').textContent = `${shown.length} printing${shown.length === 1 ? '' : 's'}`;
      if (!shown.length) { grid.innerHTML = `<p class="dim">${all.length ? 'No printing like that.' : 'The game knows no printing of this card that a list can name.'}</p>`; return; }
      more();
    }
    function more() {
      const part = shown.slice(drawn, drawn + CHUNK);
      if (!part.length) return;
      drawn += part.length;
      near.disconnect();
      const cells = part.map(p => {
        const b = document.createElement('button');
        b.type = 'button'; b.className = 'pr-card'; b.dataset.i = p.i;
        b.setAttribute('aria-pressed', String(sel === p));
        b.innerHTML = `<span class="pr-pic"></span><b translate="no">${esc(p.setName || p.set)}</b><small class="dim" translate="no">${esc([p.set, p.number && `#${p.number}`, p.year].filter(Boolean).join(' · '))}</small><span class="pr-tags"></span>`;
        grid.append(b);
        return [p, b];
      });
      if (drawn < shown.length) near.observe(grid.lastElementChild);
      learn(part).then(() => { if (!closed) for (const [p, b] of cells) if (b.isConnected) fill(p, b); if (sel) foot(); });
    }
    /** Picture and marks of one printing, once Scryfall's answer is in. */
    function fill(p, b) {
      const j = info.get(idOf(p)), src = j && (j.lang || 'en') === 'en' && imageOf(j, card.name, 'normal'), pic = b.querySelector('.pr-pic');
      if (src) { const img = Object.assign(document.createElement('img'), { alt: '', loading: 'lazy', decoding: 'async', src }); pic.replaceChildren(img); }
      else pic.replaceChildren(cardImage({ name: card.name, set: p.set, collectorNumber: p.number, art: p.art, exact: true, real: true }, { noPreview: true }));   // from this PC, or a frame with the name
      b.querySelector('.pr-tags').innerHTML = tagsOf(j).map(t => `<i>${esc(t)}</i>`).join('');
      shine(b, p);
    }
    const shine = (b, p) => b.querySelector('.pr-pic').classList.toggle('card-shine', sel === p ? finish !== 'nonfoil' : !!info.get(idOf(p)) && !finishesOf(info.get(idOf(p))).includes('nonfoil'));

    function choose(p, first) {
      sel = p;
      if (!first) { const f = finishesOf(info.get(idOf(p))); if (!f.includes(finish)) finish = f.includes('nonfoil') && finish === 'nonfoil' ? 'nonfoil' : f.find(x => x !== 'nonfoil' && finish !== 'nonfoil') || f[0]; }
      grid.querySelectorAll('.pr-card').forEach(b => { b.setAttribute('aria-pressed', String(+b.dataset.i === p.i)); shine(b, all[+b.dataset.i]); });
      foot();
    }
    function foot() {
      if (!sel) return;
      const can = finishesOf(info.get(idOf(sel)));
      if (!can.includes(finish) && info.get(idOf(sel))) finish = finish !== 'nonfoil' && can.find(f => f !== 'nonfoil') || can[0];
      use.disabled = false;
      $('.pr-sel').innerHTML = `<b translate="no">${esc(sel.setName || sel.set)}${sel.number ? ` #${esc(sel.number)}` : ''}</b>${sel.rarity ? ` <span class="dim">${esc(sel.rarity)}</span>` : ''}`;
      $('.pr-fin').innerHTML = can.map(f => `<button type="button" data-v="${f}" aria-pressed="${f === finish}">${FIN[f]}</button>`).join('');
      const b = grid.querySelector(`[data-i="${sel.i}"]`);
      if (b) shine(b, sel);
    }
  }
  /** Asks Scryfall about these printings, up to 75 with one request. No answer: they stay unknown and are asked again another time. */
  async function learn(list) {
    const want = list.filter(p => p.number && !info.has(idOf(p)) && !asked.has(idOf(p)));
    if (!want.length) { while (list.some(p => asked.has(idOf(p))) && !closed) await new Promise(r => setTimeout(r, 60)); return; }
    want.forEach(p => asked.add(idOf(p)));
    const j = await scryJson('/cards/collection', null, { identifiers: want.map(p => ({ set: idOf(p).split('/')[0], collector_number: String(p.number) })) });
    if (j) { for (const p of want) info.set(idOf(p), null); for (const c of j.data || []) info.set(`${c.set}/${String(c.collector_number).toLowerCase()}`, c); }
    want.forEach(p => asked.delete(idOf(p)));
  }
}

/**
 * The art of a deck that is no list yet (the Deck Builder). list = [{name, set, number, finish}], at = the first card; one = only that card,
 * else the next one follows until the window is closed. pick(card, {print: {set, number}, foil: {finish} | null}) puts it into the deck.
 * Answers how many cards got another picture.
 */
export async function openPrintings(list, at, { one = false, pick }) {
  let n = 0;
  for (let i = at; i < list.length; i++) {
    const c = list[i], r = await pickPrinting({ name: c.name, count: 1, print: c.set ? { set: c.set, collectorNumber: c.number } : null, foil: !!c.finish });
    if (!r) break;
    n++;
    if (!r.proxy) await pick(c, { print: { set: r.set, number: r.number }, foil: r.finish ? { finish: r.finish } : null });
    if (one) break;
  }
  return n;
}
