// Proliferate: Deck Builder, the parts without a screen: words, numbers that add up to 100, the columns of a deck, shopping lists. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import { bracketPlain } from './bracket.js';

export const COLOUR = { W: 'White', U: 'Blue', B: 'Black', R: 'Red', G: 'Green', C: 'No color' };
export const COLOUR_IS = { W: 'order, armies, healing', U: 'cards, tricks, saying no', B: 'power at a price, death', R: 'fire, speed, chaos', G: 'big creatures, lots of mana', C: 'machines and ancient things' };
/** id, name, what it is, the least and the most the buttons go to */
export const SLOTS = [['lands', 'Lands', 'Where your mana comes from', 26, 45], ['ramp', 'Ramp', 'Extra mana, so big things come sooner', 0, 20], ['draw', 'Card draw', 'Keeps your hand full', 0, 20],
  ['removal', 'Removal', 'Gets rid of one of their cards', 0, 16], ['wipes', 'Board wipes', 'Gets rid of all creatures at once', 0, 8], ['protection', 'Protection', 'Keeps your best cards safe', 0, 10]];
export const SIX = SLOTS.map(x => x[0]);
export const ONE_OF = { lands: 'land', ramp: 'ramp card', draw: 'card draw card', removal: 'removal card', wipes: 'board wipe', protection: 'protection card' };
const says = b => bracketPlain(b).replace(/^./, c => c.toUpperCase());
export const STRENGTH = { 2: [says(2), 'Like a deck you buy ready to play. Relaxed games.'], 3: [says(3), 'Better cards, quicker wins. A few famous strong ones.'], 4: [says(4), 'Very strong cards and fast wins. For a table that wants it.'] };
/** fb-0378: "You asked for Bracket 4, but this deck only reaches Bracket 2, because ..." (the server's sentence), '' when it is as strong as asked. */
export const lowSay = v => v.bracket < v.br && v.changed.find(t => /^You asked for Bracket \d/.test(t)) || '';
export const strengthName = b => says(Math.min(5, Math.max(1, b || 1)));   // the same words as on every other screen (common/bracket.js)
/** "How easy should it be?": short word, and what it means at the table. The server's CommanderLevel gives the number. */
export const LEVEL = { 1: ['Very easy', 'Play your creatures and attack. Hardly anything to remember.'], 2: ['Easy', 'One simple plan with a small twist.'], 3: ['Medium', 'A few choices every turn that matter.'],
  4: ['Hard', 'Many choices in a turn, and a lot to keep track of.'], 5: ['Expert', 'Combos, tricks with the timing, long turns.'] };
export const LEVEL_ANY = 'Easy means few choices and little to remember. Hard means combos, timing tricks and long turns. It says nothing about strength.';
/** The creature types of a group: the most popular ones with a picture, the others from A to Z. count = type id -> how many commanders. */
export function typesOf(group, types, count, big = 8) {
  const own = types.filter(t => t.in[0] === group), tops = own.filter(t => t.face && count(t) > 0).sort((a, b) => count(b) - count(a) || a.name.localeCompare(b.name)).slice(0, big);
  return { big: tops, rest: types.filter(t => t.in.includes(group) && !tops.includes(t)).sort((a, b) => a.name.localeCompare(b.name)) };
}
/** The numbers of a deck in words, the same for a way to play and for the finished deck. c = {yours, ticked, basics, buy, cost, noPrice}. */
export function tellCount(c, hasCards, priced) {
  const l = [];
  if (hasCards) l.push(['yours', c.yours, 'yours']);
  if (hasCards && c.ticked) l.push(['deck', c.ticked, 'in ticked decks']);
  l.push(['get', c.buy, 'to buy' + (c.buy && priced && c.cost >= .5 ? `, about $${Math.round(c.cost)}` : '')]);
  if (c.basics) l.push(['basic', c.basics, c.basics === 1 ? 'basic land' : 'basic lands']);
  return l;
}
export const JOB = { plan: 'fun', win: 'fun', ramp: 'mana', draw: 'draw', removal: 'ans', wipes: 'ans', protection: 'ans', lands: 'lands' };
export const JOB_NAME = { fun: ['The fun part', 'The heart of the deck'], mana: ['Extra mana', 'More mana than one land a turn'], draw: ['Card draw', 'Keeps your hand full'], ans: ['Answers', 'Stops their cards, saves yours'], lands: ['Lands', 'Where your mana comes from'] };
export const STOPS = [5, 10, 15, 20, 25, 30, 40, 50, 60, 75, 100, 125, 150, 200, 250, 300, 400, 500, 750, 1000];
export const stopOf = n => { let b = 0; STOPS.forEach((x, i) => { if (Math.abs(x - n) < Math.abs(STOPS[b] - n)) b = i; }); return b; };
export const money = n => n == null ? '' : '$' + (n < 100 ? n.toFixed(2) : Math.round(n));
export const front = n => n.split(' // ')[0];
/** "Meren of Clan Nel Toth" -> "Meren" */
export const short = n => { const s = front(n).split(',')[0]; return s.replace(/ (?:of|the) .*/, '') || s; };
export const total = m => Object.values(m).reduce((a, b) => a + b, 0);

// ------------------------------------------------------------------ the 100 places
/** How many cards of each job a deck has: {lands, ramp, draw, removal, wipes, protection, fun}. pile = name -> its pile. */
export function countsOf(m, pile) {
  const s = { fun: 0 };
  for (const p of SIX) s[p] = 0;
  for (const n in m) { const p = pile(n); s[p === 'plan' || p === 'win' ? 'fun' : p] += m[n]; }
  return s;
}
/**
 * Every one of the 100 places: six numbers, the commander(s), and the fun part gets what is left.
 * auto = the builder's own numbers, set = those the player changed, low = cards that must be in (per job), lead = 1 or 2 commanders.
 */
export function numbers(auto, set, low = {}, lead = 1) {
  const n = {}, least = { fun: low.fun || 0 };
  let six = 0;
  for (const [id, , , mn] of SLOTS) { least[id] = Math.max(low[id] || 0, set[id] == null ? 0 : mn); n[id] = Math.max(least[id], set[id] ?? auto[id] ?? 0); six += n[id]; }
  const raw = 100 - lead - six, fun = Math.max(least.fun, raw), all = lead + six + fun;
  return { a: auto, n, low: least, raw, fun, all, lead, ok: all === 100 };
}
/** One more or one less. Returns the new `set`, or null when the number can't go further. */
export function stepped(auto, set, low, lead, id, d) {
  const x = numbers(auto, set, low, lead), [, , , mn, mx] = SLOTS.find(s => s[0] === id), v = x.n[id];
  const n = d > 0 ? Math.min(Math.max(mx, v), v + d) : Math.max(Math.min(mn, v), x.low[id], v + d);
  if (n === v) return null;
  const out = { ...set };
  if (n === (auto[id] || 0)) delete out[id]; else out[id] = n;
  return out;
}
/** Back to exactly 100: what was raised most gives first; the fun part keeps a dozen cards when it can. */
export function balanced(auto, set, low, lead) {
  let out = { ...set };
  for (let k = 0; k < 140; k++) {
    const x = numbers(auto, out, low, lead), want = Math.max(12, x.low.fun);
    if (x.raw >= want || x.all <= 100 && !k) break;
    let b = null, bd = -1e9;
    for (const [id, , , mn] of SLOTS) { const v = x.n[id], a = x.a[id] || 0; if (v <= Math.max(mn, x.low[id])) continue; const s = (v - a) * 10 + v / 50; if (s > bd) { bd = s; b = id; } }
    if (b == null) break;
    const n = x.n[b] - 1;
    if (n === (x.a[b] || 0)) delete out[b]; else out[b] = n;
  }
  return out;
}
/** The numbers as the server wants them: "removal" holds the wipes too there. */
export const slotsFor = n => ({ lands: n.lands, ramp: n.ramp, draw: n.draw, removal: n.removal + n.wipes, wipes: n.wipes, protection: n.protection });

// ------------------------------------------------------------------ the deck in columns
/**
 * Every group is one block with one heading; a long one gets two or more columns under it. The blocks are placed so that the whole
 * deck is as low as possible. gs = [{l: [names]}], nc = columns, calm = a height (in lines) that is low enough. HU = a heading in lines.
 */
export const HU = 1.5;
export function place(gs0, nc, calm) {
  let gs = gs0, best = null, bs = 1e9;
  const h = Array(nc).fill(0), put = [];
  const go = (j, top, wide) => {
    if (Math.max(top, calm) + wide * .2 >= bs) return;
    if (j === gs.length) { bs = Math.max(top, calm) + wide * .2; best = put.map(p => ({ ...p })); best.top = top; return; }
    const n = gs[j].l.length;
    for (let k = 1; k <= Math.min(nc, 5, Math.ceil(n / 2) || 1); k++) {
      const per = Math.ceil(n / k);
      if (k > 1 && per === Math.ceil(n / (k - 1))) continue;
      let x = 0, y = 1e9;
      for (let i = 0; i + k <= nc; i++) { const t = Math.max(...h.slice(i, i + k)); if (t < y) { y = t; x = i; } }
      const old = h.slice(x, x + k);
      for (let i = x; i < x + k; i++) h[i] = y + HU + per;
      put.push({ g: gs[j], x, y, k, per });
      go(j + 1, Math.max(top, y + HU + per), wide + k - 1);
      put.pop();
      old.forEach((v, i) => { h[x + i] = v; });
    }
  };
  go(0, 0, 0);
  // too high in the usual order: the long groups first, or one of the others first
  if (nc > 2 && best.top > calm) {
    bs -= .3;
    const big = [...gs0].sort((a, b) => b.l.length - a.l.length);
    for (const o of [big, [...gs0].reverse(), ...gs0.slice(1).map(g => [g, ...gs0.filter(x => x !== g)])]) { gs = o; go(0, 0, 0); }
  }
  return best;
}

// ------------------------------------------------------------------ two decks beside each other
export function diff(a, b) {
  const out = [], inn = [];
  for (const i of new Set([...Object.keys(a), ...Object.keys(b)])) { const n = (b[i] || 0) - (a[i] || 0); if (n < 0) out.push([i, -n]); if (n > 0) inn.push([i, n]); }
  return { out, in: inn, n: Math.max(out.reduce((s, x) => s + x[1], 0), inn.reduce((s, x) => s + x[1], 0)) };
}
/** The answer of "compare" as lines [out, in, why]; basic lands (it only counts them) fill the places without a partner. */
export function pairsOf(r) {
  const l = r.pairs.map(p => [[p.out.name, 1], [p.in.name, 1], p.why]), out = r.out.map(c => [c.name, 1]), inn = r.in.map(c => [c.name, 1]);
  for (const [n, d] of Object.entries(r.basics || {})) (d < 0 ? out : inn).push([n, Math.abs(d)]);
  while (out.length || inn.length) {   // two Swamps out for one Island and one spell in: two lines, one card each
    const o = out[0], n = inn[0], q = o && n ? Math.min(o[1], n[1]) : (o || n)[1];
    l.push([o ? [o[0], q] : null, n ? [n[0], q] : null, '']);
    for (const [x, y] of [[o, out], [n, inn]]) if (x) { x[1] -= q; if (!x[1]) y.shift(); }
  }
  return l;
}

// ------------------------------------------------------------------ the list, and buying what is missing
/** The deck as text the whole app reads: the commander(s) first. print = name -> {set, number, finish}. */
export function deckText(cmd, m, print = () => null) {
  const line = (n, name) => { const p = print(name); return `${n} ${name}${p && p.set ? ` (${String(p.set).toUpperCase()})${p.number ? ' ' + p.number : ''}${p.finish === 'foil' ? ' *F*' : p.finish === 'etched' ? ' *E*' : ''}` : ''}`; };
  return '// Commander\n' + cmd.map(n => line(1, n)).join('\n') + '\n\n// Mainboard\n' + Object.keys(m).sort((a, b) => a.localeCompare(b)).map(n => line(m[n], n)).join('\n') + '\n';
}
const plain = n => n.normalize('NFKD').replace(/[\u0300-\u036f]/g, '').replace(/[\u2018\u2019]/g, "'");
/** A few cards are sold at TCGplayer under a longer name only (data/tcgplayer-names.json). */
let sold = {};
export const soldAs = names => { sold = names || {}; };
export const tcgName = n => sold[plain(front(n))] || plain(front(n));
export const tcgCard = c => c.pid ? 'https://www.tcgplayer.com/product/' + c.pid : 'https://www.tcgplayer.com/search/magic/product?productLineName=magic&q=' + encodeURIComponent(front(c.n));
/** l = [[name, how many]] */
export const tcgList = l => 'https://www.tcgplayer.com/massentry?productline=Magic&c=' + encodeURIComponent(l.map(([n, q]) => `${q} ${tcgName(n)}`).join('||'));
export const shopText = l => l.map(([n, q]) => `${q} ${front(n)}`).join('\n');
/** Card Kingdom's deck builder takes the list as a posted form. */
export const CARD_KINGDOM = 'https://www.cardkingdom.com/builder';
export const ckFields = l => ({ c: l.map(([n, q]) => `${q} ${front(n)}`).join('||') });
export const fileName = n => (n.replace(/[^\p{L}\p{N} ,'+-]+/gu, '').trim() || 'Deck') + ' shopping list.txt';

// ------------------------------------------------------------------ words people type
/** kinds = [{id, n, s}], types = [{id, name}]: the plans and creature types a word means, the best first ("t:Elf" = a type). */
export function wordHits(q, kinds, types) {
  q = q.toLowerCase().trim();
  if (!q) return [];
  const out = [], one = q.replace(/ies$/, 'y').replace(/ves$/, 'f').replace(/s$/, '');
  for (const t of types) { const l = t.id.toLowerCase(), m = t.name.toLowerCase(); if (l === q || l === one || m === q) out.unshift('t:' + t.id); else if (q.length > 1 && (l.startsWith(q) || m.startsWith(q))) out.push('t:' + t.id); }
  for (const k of kinds) { const w = k.s.split(/[ ,]+/); if (k.n.toLowerCase() === q) out.unshift(k.id); else if (k.s.includes(q) || w.some(x => x.length > 2 && (x.startsWith(q) || q.startsWith(x) && x.length > 3))) out.push(k.id); }
  return [...new Set(out)];
}
/** What the colour buttons become after a press. */
export const pressed = (cols, x) => x === 'C' ? cols.includes('C') ? [] : ['C'] : cols.includes(x) ? cols.filter(y => y !== x) : 'WUBRG'.split('').filter(y => y === x || cols.includes(y));
